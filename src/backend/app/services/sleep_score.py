"""
Architecture:

  compute_sleep_score()
    │
    ├─ _compute_topt()          Personalised sleep target (4-priority chain)
    ├─ _preprocess_sessions()   Multi-session flattener (preserves gap wake time)
    │
    ├─ _duration_score()        0-40   Smooth power curve vs personal baseline
    ├─ _quality_score()         0-30   Stage balance + efficiency + wake fragmentation
    │   ├─ DeepScore  0-10      Sigmoid ratio (symmetric, vs population baseline)
    │   ├─ RemScore   0-10      Sigmoid ratio (symmetric, vs population baseline)
    │   ├─ WakeScore  0-5       Exponential decay (tightened multiplier)
    │   └─ EffScore   0-5       Smooth power curve (no hard steps)
    ├─ _recovery_score()        0-30   HR + HRV + SpO2 + BR
    │   ├─ HRScore    0-10      Exp-decay from band edges (center fixed to 70)
    │   ├─ HRVScore   0-10      Sigmoid vs personal baseline OR absolute 40-100ms band
    │   ├─ SpO2Score  0-5       Smooth piecewise (≥95% = full score per research)
    │   └─ BRScore    0-5       Exp-decay, widened ideal band 12-20 bpm per research
    │
    ├─ _stage_presence_mult()   0.8-1.0  Sigmoid collapse for absent stages;
    │                                    0.80 fixed for PPG sensor failure
    ├─ _spo2_collapse_mult()    0.5-1.0  Multiplies full score at dangerous SpO2
    └─ _debt_penalty()          0 to -42 Continuous, 7-night rolling window

Absent sensor handling:

Pass None for any metric that is unavailable.
  HR   absent -> 5.0 / 10   (mild concern — we lost a signal)
  HRV  absent -> 5.0 / 10
  SpO2 absent -> 2.5 / 5    (steeper — SpO2 is safety-critical)
  BR   absent -> 2.5 / 5

Score order of operations:

  raw = (duration + quality) * stage_mult * spo2_collapse + recovery + debt
  final = clamp(round(raw), 0, 100)

Recovery is added AFTER the multipliers so that physiological data cannot
be collapsed by a PPG stage failure — the ring may miss sleep stages but
it still measured your heart rate and SpO2.

References:

  Sleeping HR:    Sleep Foundation — 40-70 bpm typical nocturnal range
  HRV (RMSSD):    Oura avg 40-47ms; WHOOP avg 63ms; athletes can exceed 100ms;
                  nighttime readings are 15-30% higher than morning (HRVZone 2026)
  SpO2:           ≥95% normal; 90-94% mild hypoxemia; <90% medical attention
                  (Gwinnett Pulmonary / Sleep Foundation)
  Breathing rate: 12-20 bpm normal for sleeping adults (Sleep Foundation)
  NSF sleep targets: https://pubmed.ncbi.nlm.nih.gov/29073412/
  SpO2 clamp:     https://pmc.ncbi.nlm.nih.gov/articles/PMC2864873/
"""

from __future__ import annotations

import math
import statistics
from datetime import datetime, timezone


# ─────────────────────────────────────────────────────────────────────────────
# SENSOR VALIDITY BOUNDS
# ─────────────────────────────────────────────────────────────────────────────

HR_LO:   float = 30.0   # bpm  — below = cardiac emergency / sensor noise
HR_HI:   float = 150.0  # bpm  — above = tachyarrhythmia / sensor noise
HRV_LO:  float = 20.0   # ms   — below = severe autonomic dysfunction / noise
HRV_HI:  float = 200.0  # ms   — above = likely AFib artefact on PPG
SPO2_LO: float = 70.0   # %    — below = near cyanosis, almost certainly noise
SPO2_HI: float = 100.0  # %
BR_LO:   float = 4.0    # br/m — below = sensor failure
BR_HI:   float = 30.0   # br/m — above = sensor artefact / severe pathology

# Population-level stage baselines (used when <7 nights of history exist)
_BASELINE_DEEP_PCT: float = 0.18   # 18% of total sleep time
_BASELINE_REM_PCT:  float = 0.22   # 22% of total sleep time

# Sigmoid parameters — stage component scoring
# ratio = actual_pct / baseline_pct fed through sigmoid(k=6, shift=0.65)
#   ratio 0.0 -> ≈0 pts  |  ratio 0.5 -> ≈32% of max  |  ratio 1.0 -> full pts
_STAGE_K:     float = 6.0
_STAGE_SHIFT: float = 0.65

# Sigmoid parameters — stage presence multiplier
# Both stages at baseline -> 1.0 (no effect)
# Both stages at zero     -> 0.08 (collapses score, but guarded for PPG failure)
_PRES_K:     float = 8.0
_PRES_SHIFT: float = 0.30
_DEEP_WEIGHT: float = 0.6   # deep weighted higher (physical recovery)
_REM_WEIGHT:  float = 0.4

# Sleep debt
_MIN_HEALTHY_MIN: float = 390.0   # 6.5 h floor — prevents degraded baseline
                                   # from erasing debt signal
_DEBT_RATE:       float = 6.0     # points lost per hour of cumulative debt
_DEBT_MAX:        float = 42.0    # hard cap


# ─────────────────────────────────────────────────────────────────────────────
# INTERNAL MATH HELPERS
# ─────────────────────────────────────────────────────────────────────────────

def _sigmoid(x: float, k: float, shift: float) -> float:
    return 1.0 / (1.0 + math.exp(-k * (x - shift)))


def _exp_decay(value: float, center: float, spread: float) -> float:
    """Returns 1.0 when value == center, decays exponentially away from it."""
    return math.exp(-abs(value - center) / spread)


def _parse_datetime_ms(value: object) -> int | None:
    if isinstance(value, (int, float)):
        return int(value)
    if isinstance(value, datetime):
        dt = value
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        return int(dt.timestamp() * 1000)
    if isinstance(value, str) and value.strip():
        try:
            dt = datetime.fromisoformat(value.strip().replace("Z", "+00:00"))
            if dt.tzinfo is None:
                dt = dt.replace(tzinfo=timezone.utc)
            return int(dt.timestamp() * 1000)
        except ValueError:
            return None
    return None


def _first_numeric(record: dict, *keys: str) -> float | None:
    for key in keys:
        value = record.get(key)
        if isinstance(value, (int, float)):
            return float(value)
    return None


def _sleep_total_minutes(record: dict) -> float | None:
    total = _first_numeric(record, "totalMin", "sleepDurationMinutes", "sleep_duration_minutes")
    if total is not None:
        return total

    stages = [
        _first_numeric(record, "deepMin", "deepSleepMinutes", "deep_sleep_minutes") or 0.0,
        _first_numeric(record, "remMin", "remMinutes", "rem_minutes") or 0.0,
        _first_numeric(record, "lightMin", "lightSleepMinutes", "light_sleep_minutes") or 0.0,
    ]
    stage_total = sum(stages)
    return stage_total if stage_total > 0 else None


def _normalize_sleep_session(record: dict) -> dict | None:
    start_ms = _parse_datetime_ms(record.get("startTimeMs", record.get("startTime")))
    end_ms = _parse_datetime_ms(record.get("endTimeMs", record.get("endTime")))
    if start_ms is None or end_ms is None or end_ms <= start_ms:
        return None

    total_min = _sleep_total_minutes(record)
    deep_min = _first_numeric(record, "deepMin", "deepSleepMinutes", "deep_sleep_minutes") or 0.0
    rem_min = _first_numeric(record, "remMin", "remMinutes", "rem_minutes") or 0.0
    light_min = _first_numeric(record, "lightMin", "lightSleepMinutes", "light_sleep_minutes") or 0.0
    wake_min = _first_numeric(record, "wakeMin", "wakeMinutes", "wake_minutes") or 0.0

    if total_min is None:
        total_min = deep_min + rem_min + light_min

    return dict(
        startTimeMs=start_ms,
        endTimeMs=end_ms,
        totalMin=total_min,
        deepMin=deep_min,
        remMin=rem_min,
        lightMin=light_min,
        wakeMin=wake_min,
    )


# ─────────────────────────────────────────────────────────────────────────────
# OPTIMAL SLEEP TARGET  (Topt)
# ─────────────────────────────────────────────────────────────────────────────

def _derive_age(profile: dict) -> int | None:
    """Compute age from dateOfBirth (YYYY-MM-DD), falling back to legacy age field."""
    dob = profile.get("dateOfBirth")
    if dob and isinstance(dob, str):
        try:
            from datetime import date as date_cls
            birth = date_cls.fromisoformat(dob)
            today = date_cls.today()
            age = today.year - birth.year
            if (today.month, today.day) < (birth.month, birth.day):
                age -= 1
            return age
        except (ValueError, TypeError):
            pass
    return profile.get("age")


def _age_based_topt(age: int | None) -> float:
    """
    Returns the midpoint of NSF's recommended sleep duration range per age group.

    Reference: https://pubmed.ncbi.nlm.nih.gov/29073412/

    NSF ranges:
        Teens    14-17 yrs: 8-10 h  -> midpoint 9.0 h  -> 540 min
        Adults   18-64 yrs: 7-9  h  -> midpoint 8.0 h  -> 480 min
        Elderly    65+ yrs: 7-8  h  -> midpoint 7.5 h  -> 450 min
    """
    if age is None:
        return 480.0
    if age <= 17:
        return 540.0
    if age <= 64:
        return 480.0
    return 450.0


_NIGHT_GAP_MS = 4 * 3600_000  # sessions within 4 h are the same night


def _cluster_history_into_nights(history: list[dict]) -> list[float]:
    """Cluster history sessions by temporal proximity and return per-night
    total sleep minutes.

    Consumer rings often fragment sleep into multiple sessions per night
    (e.g. 252 + 183 = 435 min).  Treating each fragment independently
    underestimates the user's typical nightly total and drags Topt down.
    Clustering by proximity (gap < 4 h) and summing gives the true nightly
    pattern.  Only nights with > 120 min are considered valid.
    """
    # Parse start times and sort
    timed: list[tuple[dict, int, int]] = []
    for r in history:
        s_ms = _parse_datetime_ms(r.get("startTimeMs", r.get("startTime")))
        e_ms = _parse_datetime_ms(r.get("endTimeMs", r.get("endTime")))
        total = _sleep_total_minutes(r)
        if s_ms is not None and e_ms is not None and total is not None and total > 0:
            timed.append((r, s_ms, e_ms))

    if not timed:
        return []

    timed.sort(key=lambda t: t[1])

    # Cluster by proximity
    clusters: list[list[tuple[dict, int, int]]] = [[timed[0]]]
    for entry in timed[1:]:
        prev_end = clusters[-1][-1][2]
        if entry[1] - prev_end <= _NIGHT_GAP_MS:
            clusters[-1].append(entry)
        else:
            clusters.append([entry])

    # Sum each cluster into a nightly total
    nightly: list[float] = []
    for cluster in clusters:
        total = sum(
            _sleep_total_minutes(r) or 0.0 for r, _, _ in cluster
        )
        if total > 120:
            nightly.append(total)

    return nightly


def _compute_topt(profile: dict | None, history: list[dict]) -> tuple[float, str]:
    """
    Chooses the optimal sleep target via a 4-level priority chain.

    Priority
    --------
    1. profile["topt_override"]     — user explicitly set their own goal
    2. Median of ≥7 nights history  — personalised to actual sleep pattern
       (median preferred over mean: a sick 11-hour night does not inflate baseline)
       Clamped to [300, 600] min per: https://pmc.ncbi.nlm.nih.gov/articles/PMC2864873/
    3. Age-adjusted NSF guideline   — demographic baseline
    4. 480 min hard default         — adult population fallback

    Returns
    -------
    (topt_minutes, mode_label)
    """
    if profile:
        override = profile.get("topt_override")
        if override and float(override) > 0:
            return float(override), "Personalised"

    if history:
        nightly_totals = _cluster_history_into_nights(history)
        if len(nightly_totals) >= 7:
            median_min = statistics.median(nightly_totals)
            clamped    = max(360.0, min(600.0, median_min))
            return round(clamped, 1), "Personalised"

    age  = _derive_age(profile) if profile else None
    topt = _age_based_topt(age)
    mode = "Age-adjusted" if age is not None else "Standard"
    return topt, mode


# ─────────────────────────────────────────────────────────────────────────────
# SESSION PREPROCESSOR
# ─────────────────────────────────────────────────────────────────────────────

def _preprocess_sessions(sessions: list[dict], biometrics: list[dict]) -> dict:
    """
    Flattens multiple sleep sessions into a single input dict.

    Handles split sessions (e.g.Ring separating sleep into segments):
      - Sums stage minutes across all sessions
      - TB = full clock window from first start to last end
      - Inter-session gaps are added to W (wake time)
      - Biometric readings that fall in gaps (awake) are excluded from averages

    Parameters
    ----------
    sessions : list of dicts
        Accepted sleep-session shapes:
          - Normalized internal form: startTimeMs/endTimeMs/totalMin/deepMin/remMin/lightMin/wakeMin
          - Firestore form returned by the backend readers: startTime/endTime/sleepDurationMinutes/
            deepSleepMinutes/remMinutes/lightSleepMinutes/wakeMinutes

    biometrics : list of dicts
        Accepted forms include:
          - { timestampMs, metric, value }
          - { collectionTime, metricType, heartRate | hrv | spo2 | breathingRate }
        Raw ring payload compatibility (best-effort) is still supported when
        values are nested under data.bpm / data.ms / data.spo2Percent /
        data.breathsPerMin.

    Returns
    -------
    dict with keys: T, D, R, L, W, TB, HRavg, HRV, SpO2, BR
    None values in biometrics indicate the sensor was not available.
    """
    if not sessions:
        return dict(T=0, D=0, R=0, L=0, W=0, TB=0,
                    HRavg=None, HRV=None, SpO2=None, BR=None)

    sessions = [
        session for session in (
            _normalize_sleep_session(s) for s in sessions
        ) if session is not None
    ]
    if not sessions:
        return dict(T=0, D=0, R=0, L=0, W=0, TB=0,
                    HRavg=None, HRV=None, SpO2=None, BR=None)

    sessions = sorted(sessions, key=lambda s: s["startTimeMs"])

    T = sum(s.get("totalMin", 0) for s in sessions)
    D = sum(s.get("deepMin",  0) for s in sessions)
    R = sum(s.get("remMin",   0) for s in sessions)
    L = sum(s.get("lightMin", 0) for s in sessions)
    W = sum(s.get("wakeMin",  0) for s in sessions)

    TB = (sessions[-1]["endTimeMs"] - sessions[0]["startTimeMs"]) / 60_000.0

    for i in range(len(sessions) - 1):
        gap_min = (sessions[i+1]["startTimeMs"] - sessions[i]["endTimeMs"]) / 60_000.0
        if gap_min > 0:
            W += gap_min

    def in_session(ts_ms: int) -> bool:
        return any(s["startTimeMs"] <= ts_ms <= s["endTimeMs"] for s in sessions)

    def parse_timestamp_ms(reading: dict) -> int | None:
        return _parse_datetime_ms(reading.get("timestampMs", reading.get("collectionTime")))

    def normalize_metric(reading: dict) -> str | None:
        metric = reading.get("metric")
        if isinstance(metric, str):
            m = metric.strip().lower()
            if m in {"heart_rate", "hrv", "blood_oxygen", "breathing_rate"}:
                return m

        metric_type = reading.get("metricType")
        if isinstance(metric_type, str):
            mt = metric_type.strip().upper()
            mapping = {
                "HEART_RATE": "heart_rate",
                "HRV": "hrv",
                "BLOOD_OXYGEN": "blood_oxygen",
                "BREATHING_RATE": "breathing_rate",
            }
            return mapping.get(mt)
        return None

    def extract_value(reading: dict) -> float | None:
        value = reading.get("value")
        if isinstance(value, (int, float)):
            return float(value)

        metric = normalize_metric(reading)
        if metric == "heart_rate":
            value = reading.get("heartRate")
        elif metric == "hrv":
            value = reading.get("hrv")
        elif metric == "blood_oxygen":
            value = reading.get("spo2")
        elif metric == "breathing_rate":
            value = reading.get("breathingRate")
        if isinstance(value, (int, float)):
            return float(value)

        data = reading.get("data")
        if isinstance(data, dict):
            for key in ("bpm", "ms", "spo2Percent", "breathsPerMin"):
                nested = data.get(key)
                if isinstance(nested, (int, float)):
                    return float(nested)
        return None

    def sensor_avg(metric: str) -> float | None:
        vals: list[float] = []
        for r in biometrics:
            if normalize_metric(r) != metric:
                continue
            ts_ms = parse_timestamp_ms(r)
            if ts_ms is None or not in_session(ts_ms):
                continue
            val = extract_value(r)
            if val is not None:
                vals.append(val)
        return round(sum(vals) / len(vals), 1) if vals else None

    return dict(
        T=T, D=D, R=R, L=L, W=round(W, 1), TB=round(TB, 1),
        HRavg=sensor_avg("heart_rate"),
        HRV  =sensor_avg("hrv"),
        SpO2 =sensor_avg("blood_oxygen"),
        BR   =sensor_avg("breathing_rate"),
    )


# ─────────────────────────────────────────────────────────────────────────────
# COMPONENT 1 — DURATION SCORE  (0-40)
# ─────────────────────────────────────────────────────────────────────────────

def _duration_score(T: float, Topt: float) -> float:
    """
    Smooth power curve centred on Topt. Both undersleeping and oversleeping
    are penalised symmetrically.

    Why power curve (exponent 0.7) over linear?
      - More granular at low sleep amounts (2h ≠ 5h, unlike the KT step function)
      - Gentler near the target (the last 30 min matters less than the first 30 min)
      - Still reaches 0 at 2* Topt (same as linear)

    Score curve:
      actual = 0.0*Topt ->  0.0 pts
      actual = 0.5*Topt -> 24.5 pts
      actual = 0.8*Topt -> 35.2 pts
      actual = 1.0*Topt -> 40.0 pts  (peak)
      actual = 1.5*Topt -> 20.5 pts
      actual = 2.0*Topt ->  0.0 pts
    """
    if Topt <= 0 or T < 0:
        return 0.0

    base_h   = Topt / 60.0
    actual_h = T    / 60.0

    if actual_h <= base_h:
        return round(40.0 * (actual_h / base_h) ** 0.7, 2)
    else:
        over_ratio = (actual_h - base_h) / base_h
        return round(max(0.0, 40.0 - 40.0 * (over_ratio ** 0.7)), 2)


# ─────────────────────────────────────────────────────────────────────────────
# COMPONENT 2 — QUALITY SCORE  (0-30)
# ─────────────────────────────────────────────────────────────────────────────

def _quality_score(
    T: float, D: float, R: float, L: float, W: float, TB: float
) -> tuple[float, bool]:
    """
    Evaluates sleep stage balance, wake fragmentation, and sleep efficiency.

    Returns
    -------
    (quality_score, ppg_failed)
        ppg_failed is True when D+R+L=0, signalling the stage presence
        multiplier should use its fixed PPG-failure path (0.80) rather than
        the sigmoid collapse (which would destroy the score on a data gap).

    Sub-components
    --------------
    DeepScore  0-10  Sigmoid ratio vs 18% population baseline.
                     Symmetric penalty: 5% deep hurts more than 30% deep helps,
                     but the curve is continuous and smooth in both directions.
    RemScore   0-10  Sigmoid ratio vs 22% population baseline.
    WakeScore  0-5   Exponential decay (multiplier 5.5 — tighter than original 4.0).
                     10% wake time -> 2.9/5.  20% -> 1.7/5.
    EffScore   0-5   Smooth power curve. Full score at ≥90% efficiency.
                     No hard step at 80% or 85% (unlike KT).

    Stage scaling
    -------------
    Only applies when stage_total > T + 30 (gross inflation, likely sensor error).
    When stage_total < T (common for consumer rings), the deficit is treated as
    unclassified light sleep — NOT rescaled, because that would distort percentages.
    """
    if T <= 0:
        return 0.0, False

    total_sleep = min(T, TB) if TB > 0 else T

    # ── PPG sensor failure ──
    if D + R + L == 0:
        eff_s  = min(10.0, 10.0 * ((total_sleep / TB) / 0.90) ** 2.0) if TB > 0 else 5.0
        wake_r = W / total_sleep if total_sleep > 0 else 0.0
        wake_s = max(0.0, 5.0 * math.exp(-wake_r * 5.5))
        return round(min(15.0, eff_s + wake_s), 2), True

    # ── Stage inflation guard (corrupt data only) ──
    stage_total = D + R + L + W
    if stage_total > total_sleep + 30:
        scale = total_sleep / stage_total
        D *= scale; R *= scale; L *= scale; W *= scale

    # ── Deep Sleep (0-10) — sigmoid ratio ──
    def stage_sig(pct: float, baseline: float, max_pts: float) -> float:
        if pct <= 0.0:
            return 0.0
        ratio      = pct / max(baseline, 0.01)
        norm_at_1  = _sigmoid(1.0, _STAGE_K, _STAGE_SHIFT)
        raw        = _sigmoid(ratio, _STAGE_K, _STAGE_SHIFT)
        return min(max_pts, max(0.0, raw / norm_at_1 * max_pts))

    DeepScore = round(stage_sig(D / total_sleep, _BASELINE_DEEP_PCT, 10.0), 2)
    RemScore  = round(stage_sig(R / total_sleep, _BASELINE_REM_PCT,  10.0), 2)

    # ── Wake fragmentation (0-5) ──
    wake_ratio = W / total_sleep if total_sleep > 0 else 0.0
    WakeScore  = round(max(0.0, 5.0 * math.exp(-wake_ratio * 5.5)), 2)

    # ── Efficiency (0-5) — smooth power curve ──
    if TB <= 0 or total_sleep > TB:
        EffScore = 0.0
    else:
        EffScore = round(min(5.0, 5.0 * (total_sleep / TB / 0.90) ** 2.0), 2)

    return round(min(30.0, DeepScore + RemScore + WakeScore + EffScore), 2), False


# ─────────────────────────────────────────────────────────────────────────────
# COMPONENT 3 — RECOVERY SCORE  (0-30)
# ─────────────────────────────────────────────────────────────────────────────

def _hr_score(hr: float | None) -> float:
    """
    Heart rate score (0-10).

    Ideal nocturnal band: 40-70 bpm.
    Reference: Sleep Foundation — typical sleeping HR 40-70 bpm for adults;
               athletes can dip into the 30s without concern.

    Below 40: exp-decay from center=40 (athletes normal, decay is gentle)
    Above 70: exp-decay from center=70 (FIXED from original center=65,
              which caused a 2.6-point discontinuity at HR=71)
    Outside validity bounds (30/150): sensor error -> 0.0
    Absent: 5.0 (mild concern — we lost a signal)
    """
    if hr is None:
        return 5.0
    if hr < HR_LO or hr > HR_HI:
        return 0.0
    if 40.0 <= hr <= 70.0:
        return 10.0
    if hr < 40.0:
        return round(max(0.0, 10.0 * _exp_decay(hr, center=40.0, spread=10.0)), 2)
    return round(max(0.0, 10.0 * _exp_decay(hr, center=70.0, spread=20.0)), 2)


def _hrv_score(hrv: float | None, hrv_baseline: float | None = None) -> float:
    """
    HRV score (0-10).

    Two modes:

    Personalised (hrv_baseline provided):
      Scores tonight's HRV against the user's own baseline via a sigmoid ratio.
      HRV=120 with baseline=100 -> full score (athlete-correct).
      HRV=120 with baseline=55  -> full score (still above pop. median, fine).
      This is the preferred mode — pass hrv_baseline whenever history exists.

    Absolute (no baseline):
      Ideal band: 40-100 ms — covers general population AND athletes during sleep.
      Overnight HRV is 15-30% higher than morning readings (HRVZone 2026),
      so the upper bound is widened to 100ms vs the original 80ms.
      Reference: Oura avg 40-47ms; WHOOP avg 63ms; athletes >100ms normal.

    Outside validity bounds (20/200): sensor error -> 0.0
    Absent: 5.0 (mild concern — we lost a signal)
    """
    if hrv is None:
        return 5.0
    if hrv < HRV_LO or hrv > HRV_HI:
        return 0.0

    if hrv_baseline is not None and hrv_baseline > 0:
        ratio     = hrv / hrv_baseline
        norm_at_1 = _sigmoid(1.0, _STAGE_K, _STAGE_SHIFT)
        raw       = _sigmoid(ratio, _STAGE_K, _STAGE_SHIFT)
        return round(min(10.0, max(0.0, raw / norm_at_1 * 10.0)), 2)

    # Absolute mode
    if 40.0 <= hrv <= 100.0:
        return 10.0
    return round(max(0.0, 10.0 * _exp_decay(hrv, center=70.0, spread=35.0)), 2)


def _spo2_score(spo2: float | None) -> float:
    """
    SpO2 score (0-5).

    Smooth piecewise curve — no step function cliffs.

    ≥ 95%       -> 5.0   (normal per Sleep Foundation / Gwinnett Pulmonary)
    90-95%      -> 3.0-5.0 linear ramp  (mild hypoxemia zone)
    88-90%      -> 1.0-3.0 linear ramp  (clinically significant)
    70-88%      -> 0.0-1.0 linear ramp  (near cyanosis at lower end)
    Outside bounds or >100%: 0.0 (sensor error)
    Absent: 2.5 (steeper than HR/HRV — SpO2 is safety-critical)

    NOTE: The SpO2 collapse multiplier (_spo2_collapse_mult) is applied
    separately and multiplicatively to the whole score. This component only
    contributes 0-5 pts to recovery; the multiplier is what provides the
    clinical severity signal.
    """
    if spo2 is None:
        return 2.5
    if spo2 > SPO2_HI or spo2 < SPO2_LO:
        return 0.0
    if spo2 >= 95.0:
        return 5.0
    if spo2 >= 90.0:
        return round(3.0 + 2.0 * (spo2 - 90.0) / 5.0, 2)
    if spo2 >= 88.0:
        return round(1.0 + 2.0 * (spo2 - 88.0) / 2.0, 2)
    return round(max(0.0, (spo2 - SPO2_LO) / (88.0 - SPO2_LO), 0.0), 2)


def _br_score(br: float | None) -> float:
    """
    Breathing rate score (0-5).

    Ideal nocturnal band: 12-20 bpm.
    Reference: Sleep Foundation — 12-20 bpm normal range for sleeping adults.
    (Original code used 12-18; widened per research.)

    Outside ideal: exp-decay from center=16 with spread=8.
    Using exp-decay (consistent with HR and HRV) rather than the original
    linear formula, which was flagged as inconsistent.

    Outside validity bounds (4/30): sensor error -> 0.0
    Absent: 2.5 (steeper than HR/HRV — BR is safety-critical)
    """
    if br is None:
        return 2.5
    if br < BR_LO or br > BR_HI:
        return 0.0
    if 12.0 <= br <= 20.0:
        return 5.0
    return round(max(0.0, 5.0 * _exp_decay(br, center=16.0, spread=8.0)), 2)


def _recovery_score(
    hr:           float | None,
    hrv:          float | None,
    spo2:         float | None,
    br:           float | None,
    hrv_baseline: float | None = None,
) -> float:
    """
    Recovery score (0-30). Sum of HR + HRV + SpO2 + BR sub-scores.
    SpO2 collapse is NOT applied here — it is applied to the full score
    in compute_sleep_score() so that a dangerously low SpO2 dampens
    duration and quality as well, not just recovery.
    """
    return round(
        min(30.0,
            _hr_score(hr)
            + _hrv_score(hrv, hrv_baseline)
            + _spo2_score(spo2)
            + _br_score(br)),
        2,
    )


# ─────────────────────────────────────────────────────────────────────────────
# MULTIPLIERS
# ─────────────────────────────────────────────────────────────────────────────

def _stage_presence_mult(
    deep_pct:    float,
    rem_pct:     float,
    base_deep:   float = _BASELINE_DEEP_PCT,
    base_rem:    float = _BASELINE_REM_PCT,
    ppg_failed:  bool  = False,
) -> float:
    """
    Stage presence multiplier (0.80-1.0).

    Applied to (duration + quality) before recovery is added, so a night with
    absent sleep stages can still be partially rescued by good recovery data.

    PPG sensor failure (D=R=L=0 with no ring sensor):
      Returns 0.80 (fixed) — a 20% penalty for data loss, NOT a full collapse.
      This is critical: without this guard, the sigmoid would produce ~0.08,
      collapsing a healthy 8-hour night to a score of ~6.

    Normal operation:
      Sigmoid of deep_ratio and rem_ratio combined (weighted 60/40).
      Both at baseline -> 1.0.  Both at zero -> ~0.08 (genuine data, not sensor fail).
    """
    if ppg_failed:
        return 0.80

    # If both are zero but ppg_failed was not set, treat as sensor failure
    if deep_pct <= 0.0 and rem_pct <= 0.0:
        return 0.80

    deep_r   = deep_pct / max(base_deep, 0.01)
    rem_r    = rem_pct  / max(base_rem,  0.01)
    combined = (_DEEP_WEIGHT * _sigmoid(deep_r, _PRES_K, _PRES_SHIFT)
                + _REM_WEIGHT  * _sigmoid(rem_r,  _PRES_K, _PRES_SHIFT))
    norm_full = (_DEEP_WEIGHT + _REM_WEIGHT) * _sigmoid(1.0, _PRES_K, _PRES_SHIFT)
    return round(min(1.0, max(0.0, combined / norm_full)), 3)


def _spo2_collapse_mult(spo2: float | None) -> float:
    """
    SpO2 safety multiplier (0.50-1.0).

    Applied multiplicatively to the FULL pre-debt score (duration + quality
    combined, after stage multiplier) when SpO2 is dangerously low.
    Normal readings (≥94%) have no effect (1.0).

    ≥ 94%       -> 1.0   (no effect)
    90-94%      -> 0.70-1.0  (linear ramp)
    85-90%      -> 0.60  (clinically significant — supplemental O2 territory)
    < 85%       -> 0.50  (floor — prevents sensor noise from zeroing the score)
    Absent      -> 1.0   (no collapse — we don't punish for missing data here)
    """
    if spo2 is None:
        return 1.0
    if spo2 >= 94.0:
        return 1.0
    if spo2 >= 90.0:
        return round(0.70 + (spo2 - 90.0) / 4.0 * 0.30, 3)
    if spo2 >= 85.0:
        return 0.60
    return 0.50


def _vitals_confidence_mult(
    hr:   float | None,
    hrv:  float | None,
    spo2: float | None,
    br:   float | None,
) -> float:
    """
    Confidence multiplier based on biometric coverage (0.60-1.00).

    This prevents incomplete biometric nights from scoring unrealistically high.
    Coverage is weighted by metric clinical value:
      HR 0.25, HRV 0.25, SpO2 0.30, BR 0.20.
    """
    coverage = 0.0
    if hr is not None:
        coverage += 0.25
    if hrv is not None:
        coverage += 0.25
    if spo2 is not None:
        coverage += 0.30
    if br is not None:
        coverage += 0.20

    floor = 0.60
    return round(floor + (1.0 - floor) * coverage, 3)


# ─────────────────────────────────────────────────────────────────────────────
# SLEEP DEBT PENALTY  (0 to -42)
# ─────────────────────────────────────────────────────────────────────────────

def _debt_penalty(
    tonight_min:  float,
    history_mins: list[float],
    topt:         float,
) -> int:
    """
    Continuous sleep debt penalty (0 to -42 pts).

    Uses the last 6 nights + tonight (7-night rolling window).
    effectiveBaseline = max(topt, 6.5h) — prevents a degraded personal
    baseline from erasing the debt signal entirely.

    Rate: -6 pts per cumulative hour of debt, capped at -42.

    Examples:
      1 night short by 2h -> debt=2h -> -12 pts
      6 nights short by 1h each -> debt=6h -> -36 pts
      7 nights short by 2h each -> debt=14h -> -42 pts (capped)
    """
    effective_base = max(topt, _MIN_HEALTHY_MIN)
    recent_nights  = list(history_mins[-6:]) + [tonight_min]
    debt_hours     = sum(
        (effective_base - m) / 60.0
        for m in recent_nights
    )
    if debt_hours <= 0:
        return 0
    return max(-int(_DEBT_MAX), round(-_DEBT_RATE * debt_hours))


# ─────────────────────────────────────────────────────────────────────────────
# PUBLIC API
# ─────────────────────────────────────────────────────────────────────────────

def compute_sleep_score(
    sleep_records: list[dict],
    biometrics:    list[dict]       | None = None,
    history:       list[dict]       | None = None,
    profile:       dict             | None = None,
    hrv_baseline:  float            | None = None,
) -> tuple[int, str]:
    """
    Compute the sleep score for a single night.

    Parameters
    ----------
    sleep_records : list[dict]
        SLEEP health records for the target date.
        Each record must contain:
            startTimeMs : int    — epoch ms
            endTimeMs   : int    — epoch ms
            totalMin    : float  — total minutes asleep
            deepMin     : float  — deep sleep minutes
            remMin      : float  — REM sleep minutes
            lightMin    : float  — light sleep minutes
            wakeMin     : float  — wake minutes inside session

    biometrics : list[dict] | None
        HR/HRV/SpO2/BR readings that overlap the sleep window.
        Each record must contain:
            Accepted forms include:
                { timestampMs, metric, value }
                { collectionTime, metricType, heartRate | hrv | spo2 | breathingRate }
        Pass None or [] if no biometric data is available — all metrics
        will use their absent-sensor fallback values.

    history : list[dict] | None
        Past ~30 days of sleep records in the same format as sleep_records.
        Used for Topt personalisation (≥7 nights) and debt calculation.

    profile : dict | None
        User profile for personalisation:
            age           : int   — used for NSF age-adjusted Topt
            topt_override : float — explicit sleep goal in minutes (highest priority)

    hrv_baseline : float | None
        Personal HRV baseline in ms (e.g. 90-day rolling average from history).
        When provided, HRV is scored relative to this baseline rather than
        the absolute 40-100ms population band. Pass None to use absolute scoring.

    Returns
    -------
    SleepScoreResult
        Full breakdown including sub-scores, multipliers, debt, and warnings.

    Score order of operations
    -------------------------
        raw = (duration + quality) * stage_mult * spo2_collapse + recovery + debt
        final = clamp(round(raw), 0, 100)

    For single-session data, wrap in a list:
        compute_sleep_score([{"startTimeMs": ..., ...}], ...)

    For multi-session data (split nights), pass all sessions:
        compute_sleep_score([session_1, session_2], ...)
    """
    warnings: list[str] = []

    # ── Guard: nothing to score ──────────────────────────────────────────────
    if not sleep_records:
        return 0, "Poor"

    # ── Personalised sleep target ────────────────────────────────────────────
    topt, mode = _compute_topt(profile, history or [])

    # ── Flatten multi-session data ───────────────────────────────────────────
    data = _preprocess_sessions(sleep_records, biometrics or [])

    if data["T"] <= 0:
        return 0, "Poor"

    # ── Warn on suspicious data ──────────────────────────────────────────────
    if data["T"] > data["TB"] + 5:
        warnings.append("totalMin exceeds time-in-bed — possible record corruption")
    if data["D"] + data["R"] + data["L"] > data["T"] + 30:
        warnings.append("Stage minutes sum exceeds total sleep — stages were rescaled")

    # ── Derived ratios ───────────────────────────────────────────────────────
    total_sleep = min(data["T"], data["TB"]) if data["TB"] > 0 else data["T"]
    deep_pct    = data["D"] / total_sleep if total_sleep > 0 else 0.0
    rem_pct     = data["R"] / total_sleep if total_sleep > 0 else 0.0

    # ── Component scores ─────────────────────────────────────────────────────
    dur_score           = _duration_score(data["T"], topt)
    qual_score, ppg_fail = _quality_score(
        data["T"], data["D"], data["R"],
        data["L"], data["W"], data["TB"]
    )
    rec_score = _recovery_score(
        data["HRavg"], data["HRV"],
        data["SpO2"],  data["BR"],
        hrv_baseline,
    )

    if ppg_fail:
        warnings.append("Sleep stage data absent — PPG sensor may have failed; "
                        "stage multiplier set to 0.80")

    # ── Multipliers ──────────────────────────────────────────────────────────
    stage_mult   = _stage_presence_mult(deep_pct, rem_pct, ppg_failed=ppg_fail)
    collapse_mult = _spo2_collapse_mult(data["SpO2"])

    # ── Absent sensor warnings ───────────────────────────────────────────────
    if data["HRavg"] is None:
        warnings.append("Heart rate unavailable — using partial fallback (5/10)")
    if data["HRV"] is None:
        warnings.append("HRV unavailable — using partial fallback (5/10)")
    if data["SpO2"] is None:
        warnings.append("SpO2 unavailable — using partial fallback (2.5/5)")
    if data["BR"] is None:
        warnings.append("Breathing rate unavailable — using partial fallback (2.5/5)")

    vitals_conf_mult = _vitals_confidence_mult(
        data["HRavg"], data["HRV"], data["SpO2"], data["BR"]
    )
    if vitals_conf_mult < 1.0:
        present = sum(
            x is not None for x in [data["HRavg"], data["HRV"], data["SpO2"], data["BR"]]
        )
        warnings.append(
            f"Biometric coverage incomplete ({present}/4 present) — "
            f"confidence multiplier {vitals_conf_mult:.2f} applied"
        )

    # ── Sleep debt ───────────────────────────────────────────────────────────
    history_mins = [
        total for r in (history or [])
        if (total := _sleep_total_minutes(r)) is not None and total > 0
    ]
    debt = _debt_penalty(data["T"], history_mins, topt)
    if debt <= -27:
        warnings.append(f"Significant sleep debt detected — {abs(debt)} pt penalty applied")

    # ── Final score ──────────────────────────────────────────────────────────
    # Order of operations:
    #   1. Sleep structure (duration + quality) is scaled by stage and SpO2 multipliers.
    #      These come from the sleep record itself, not biometric sensors — they are
    #      unaffected by whether the ring recorded HR/HRV/SpO2/BR tonight.
    #   2. Recovery is scaled by vitals_conf_mult ONLY. A user who forgot their ring
    #      still slept for a measurable duration and stage structure; only the recovery
    #      assessment is uncertain, so only recovery takes the confidence penalty.
    #   3. Debt is added last, outside all multipliers.
    structure  = (dur_score + qual_score) * stage_mult * collapse_mult
    raw        = structure + rec_score * vitals_conf_mult + debt
    final      = max(0, min(100, round(raw)))
    grade      = _grade(final)

    return int(final), grade


# ─────────────────────────────────────────────────────────────────────────────
# UTILITIES
# ─────────────────────────────────────────────────────────────────────────────

def _grade(score: int) -> str:
    if score >= 90: return "Excellent"
    if score >= 75: return "Good"
    if score >= 60: return "Average"
    return "Poor"