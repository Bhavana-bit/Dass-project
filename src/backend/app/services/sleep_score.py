"""Sleep score computation — STUB.

This module will eventually host the full algorithm (adapted from
``sleepscore_backend/pranathi_v1/sleepscorealgo.py`` and the personalised
variant in ``parth_v1/SleepScoreCalculator.kt``).

For now it returns hardcoded values so the API framework can be tested
end-to-end without coupling to the real algorithm.
"""

import math
import statistics

# ─────────────────────────────────────────────
# SENSOR VALIDITY BOUNDS
# ─────────────────────────────────────────────
TOPT_DEFAULT     = 480 
HR_LOWER_BOUND   = 30;  HR_UPPER_BOUND   = 150
HRV_LOWER_BOUND  = 20;  HRV_UPPER_BOUND  = 200
SPO2_LOWER_BOUND = 70;  SPO2_UPPER_BOUND = 100
BR_LOWER_BOUND   = 4;   BR_UPPER_BOUND   = 30


def _exp_decay(value: float, center: float, spread: float) -> float:
    return math.exp(-abs(value - center) / spread)


def _age_based_topt(age: int | None) -> float:
    """
    Returns the MIDPOINT of NSF's recommended sleep duration range per age group.

    reference: https://pubmed.ncbi.nlm.nih.gov/29073412/

    NSF Recommended Ranges:
        Teenagers  (14–17 yrs): 8–10 h  → midpoint = 9.0 h  → 540 min
        Young adults (18–25):   7–9 h   → midpoint = 8.0 h  → 480 min
        Adults     (26–64 yrs): 7–9 h   → midpoint = 8.0 h  → 480 min
        Older adults (65+ yrs): 7–8 h   → midpoint = 7.5 h  → 450 min

    Why midpoint?
        The NSF gives ranges, not a single "correct" value, because sleep
        needs vary person to person. The midpoint is the most defensible
        This value is then overridden by history-based personalisation
        when ≥7 nights of data exist, making the midpoint just a fallback.
        
        Why not average?
        Normal nights:  450, 460, 455, 448, 452, 458  (6 nights ~7.5h)
        Sick night:     660 min (11h)
        Average = (450+460+455+448+452+458+660) / 7 = 483 min  ← pulled up by sickness
        Median  = 455 min  ← ignores the outlier, reflects true pattern
    """
    if age is None:
        return 480.0  # default adult midpoint

    if age < 14:
        # Below 14 not relevant for this app (wearable for adults/teens)
        return 540.0  # use teen value as fallback
    elif age <= 17:
        # Teens 14–17: NSF range 8–10h → midpoint = 9h
        return 540.0
    elif age <= 64:
        # Adults 18–64: NSF range 7–9h → midpoint = 8h
        return 480.0
    else:
        # Older adults 65+: NSF range 7–8h → midpoint = 7.5h
        return 450.0


def _compute_topt(profile: dict | None, history: list[dict]) -> float:
    """
    Decides the optimal sleep target (Topt) using this priority:

    1. profile["topt_override"]  — user explicitly set their own goal
    2. median of last 30 days    — personalised to their actual pattern
       (only used when ≥7 valid history nights exist)
    3. age-adjusted default      — from Sleep Foundation guidelines
    4. hard default 480 min      — if nothing else is available

    Why median and not average?
      Average gets pulled by outlier nights (illness, travel).
      Median gives the "typical" night for that person.
      
    why clamp median to [300, 600]?
    https://pmc.ncbi.nlm.nih.gov/articles/PMC2864873/  
    """
    if profile:
        override = profile.get("topt_override")
        if override and override > 0:
            return float(override)

    if history and len(history) >= 7:
        totals = [r["totalMin"] for r in history if r.get("totalMin", 0) > 0]
        if totals:
            median_sleep = statistics.median(totals)
            median_sleep = max(300.0, min(600.0, median_sleep))  # clamp
            return round(median_sleep, 1)

    age = profile.get("age") if profile else None
    return _age_based_topt(age)


def _preprocess_sessions(sessions: list[dict], biometrics: list[dict]) -> dict:
    """
    Converts raw sleep_records + biometrics into flat T/D/R/L/W/TB/HR/HRV/SpO2/BR.

    Key things it handles:
    - Multiple sessions in one night (YCBT Ring splits sessions)
    - Inter-session gaps counted as wake time
    - Biometric readings inside awake gaps are excluded from averages
    """
    if not sessions:
        return dict(T=0, D=0, R=0, L=0, W=0, TB=0,
                    HRavg=0.0, HRV=0.0, SpO2=0.0, BR=0.0)

    sessions = sorted(sessions, key=lambda s: s["startTimeMs"])

    T = sum(s.get("totalMin", 0) for s in sessions)
    D = sum(s.get("deepMin",  0) for s in sessions)
    R = sum(s.get("remMin",   0) for s in sessions)
    L = sum(s.get("lightMin", 0) for s in sessions)
    W = sum(s.get("wakeMin",  0) for s in sessions)

    # TB = full clock window from first sleep start to last sleep end
    TB = (sessions[-1]["endTimeMs"] - sessions[0]["startTimeMs"]) / 60000.0

    # add gaps between sessions into wake time
    for i in range(len(sessions) - 1):
        gap_min = (sessions[i+1]["startTimeMs"] - sessions[i]["endTimeMs"]) / 60000.0
        if gap_min > 0:
            W += gap_min

    # only average biometrics that fall inside actual sleep windows
    def in_session(ts_ms: int) -> bool:
        return any(s["startTimeMs"] <= ts_ms <= s["endTimeMs"] for s in sessions)

    def avg(metric: str) -> float:
        vals = [r["value"] for r in biometrics
                if r.get("metric") == metric and in_session(r.get("timestampMs", -1))]
        return round(sum(vals) / len(vals), 1) if vals else 0.0

    return dict(
        T=T, D=D, R=R, L=L, W=round(W, 1), TB=round(TB, 1),
        HRavg=avg("heart_rate"),
        HRV  =avg("hrv"),
        SpO2 =avg("blood_oxygen"),
        BR   =avg("breathing_rate"),
    )


def _compute_duration_score(T: float, Topt: float) -> float:
    """
    0–40 points. Symmetric: both undersleeping and oversleeping are penalised.
    """
    if Topt <= 0:
        return 0.0
    if T <= Topt:
        return round((T / Topt) * 40.0, 2)
    else:
        return round(max(0.0, 40.0 - ((T - Topt) / Topt) * 40.0), 2)


def _compute_quality_score(T, D, R, L, W, TB) -> float:
    """
    0–30 points. Evaluates sleep stage balance + efficiency.
    """
    if T <= 0:
        return 0.0

    # T can never exceed TB
    total_sleep = min(T, TB) if TB > 0 else T

    if D + R + L == 0:
        return 15.0  # sensor failure — give partial credit

    # scale stages if they don't add up to total_sleep
    stage_total = D + R + L + W
    if stage_total > 0 and abs(stage_total - total_sleep) > 10:
        scale = total_sleep / stage_total
        D *= scale; R *= scale; L *= scale; W *= scale

    # Deep Sleep (0–10) — ideal 15–20%
    Deep_pct = D / total_sleep
    max_deep_deviation = 0.18 if Deep_pct < 0.18 else 0.82
    DeepScore = (10.0 if 0.15 <= Deep_pct <= 0.20
                 else max(0.0, 10.0 * (1.0 - abs(Deep_pct - 0.18) / max_deep_deviation)))

    # REM Sleep (0–10) — ideal 20–25%
    REM_pct = R / total_sleep
    max_rem_deviation = 0.22 if REM_pct < 0.22 else 0.78
    RemScore = (10.0 if 0.20 <= REM_pct <= 0.25
                else max(0.0, 10.0 * (1.0 - abs(REM_pct - 0.22) / max_rem_deviation)))

    # Wake Score (0–5) — exponential decay
    WakeScore = max(0.0, 5.0 * math.exp(-(W / total_sleep) * 4.0))

    # Efficiency Score (0–5) 
    if TB <= 0 or total_sleep > TB:
        EfficiencyScore = 0.0
    else:
        EfficiencyScore = min(5.0, 5.0 * (total_sleep / TB) / 0.85)

    return round(min(30.0, DeepScore + RemScore + WakeScore + EfficiencyScore), 2)


def _compute_recovery_score(HRavg, HRV, SpO2, BR) -> float:
    """
    0–30 points. Physiological recovery via HR, HRV, SpO2, BR.
    """
    # HR Score (0–10)
    if HRavg < HR_LOWER_BOUND or HRavg > HR_UPPER_BOUND:
        HRScore = 0.0
    elif 40 <= HRavg <= 70:
        HRScore = 10.0
    elif HRavg < 40:
        HRScore = 10.0 * _exp_decay(HRavg, center=40, spread=10)
    else:
        HRScore = 10.0 * _exp_decay(HRavg, center=65, spread=20)
    HRScore = max(0.0, HRScore)

    # HRV Score (0–10)
    if HRV < HRV_LOWER_BOUND or HRV > HRV_UPPER_BOUND:
        HRVScore = 0.0
    elif 40 <= HRV <= 80:
        HRVScore = 10.0
    else:
        HRVScore = max(0.0, 10.0 * _exp_decay(HRV, center=60.0, spread=30.0))

    # SpO2 Score (0–5)
    if SpO2 > SPO2_UPPER_BOUND or SpO2 < SPO2_LOWER_BOUND:
        SpO2Score = 0.0
    elif SpO2 >= 96: SpO2Score = 5.0
    elif SpO2 >= 94: SpO2Score = 4.0
    elif SpO2 >= 92: SpO2Score = 3.0
    else:            SpO2Score = 1.0

    # BR Score (0–5)
    if BR < BR_LOWER_BOUND or BR > BR_UPPER_BOUND:
        BRScore = 0.0
    elif 12 <= BR <= 18:
        BRScore = 5.0
    else:
        if BR < 12:
            deviation = 12.0 - BR
            max_deviation = 12.0 - BR_LOWER_BOUND   # = 8
        else:
            deviation = BR - 18.0
            max_deviation = BR_UPPER_BOUND - 18.0   # = 12
        BRScore = max(0.0, 5.0 * (1.0 - deviation / max_deviation))

    return round(min(30.0, HRScore + HRVScore + SpO2Score + BRScore), 2)

def compute_sleep_score(
    sleep_records: list[dict],
    biometrics:    list[dict],
    history:       list[dict],
    profile:       dict | None,
) -> tuple[int, str]:
    """
    Compute a sleep score and grade label.

    Parameters
    ----------
    sleep_records : SLEEP health records for the target date.
        Each record: { startTimeMs, endTimeMs, totalMin,
                       deepMin, remMin, lightMin, wakeMin }

    biometrics : HR/HRV/SpO2/BR readings overlapping the sleep window.
        Each record: { timestampMs, metric, value }
        metric values: "heart_rate" | "hrv" | "blood_oxygen" | "breathing_rate"

    history : Past ~30 days of SLEEP records for personalised Topt.
        Same structure as sleep_records.

    profile : User profile for personalisation. May contain:
        { "age": int, "topt_override": float | None }

    Returns
    -------
    (score, grade)
        score ∈ [0, 100]
        grade ∈ "Excellent" | "Good" | "Average" | "Poor"
    """

    # ── Step 1: guard — nothing to score ──
    if not sleep_records:
        return 0, "Poor"

    # ── Step 2: decide optimal sleep target ──
    Topt = _compute_topt(profile, history or [])

    # ── Step 3: flatten multi-session data ──
    data = _preprocess_sessions(sleep_records, biometrics or [])

    # ── Step 4: guard — T=0 means no actual sleep ──
    if data["T"] <= 0:
        return 0, "Poor"

    # ── Step 5: compute the 3 sub-scores ──
    d = _compute_duration_score(data["T"], Topt)
    q = _compute_quality_score(
            data["T"], data["D"], data["R"],
            data["L"], data["W"], data["TB"])
    r = _compute_recovery_score(
            data["HRavg"], data["HRV"],
            data["SpO2"],  data["BR"])

    # ── Step 6: combine and grade ──
    total = round(min(100.0, d + q + r), 2)
    grade = ("Excellent" if total >= 90 else
             "Good"      if total >= 75 else
             "Average"   if total >= 60 else "Poor")

    return int(total), grade