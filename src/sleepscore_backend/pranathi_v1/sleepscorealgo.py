"""
SLEEP SCORE ALGORITHM
---------------------
Components:
  1) Duration Score   (0–40)   40%
  2) Quality Score    (0–30)   30%
  3) Recovery Score   (0–30)   30%

"""

import math

# ─────────────────────────────────────────────
# SENSOR VALIDITY BOUNDS
# ─────────────────────────────────────────────

TOPT_DEFAULT     = 480   # minutes (8 hours) — Sleep Foundation adult recommendation

HR_LOWER_BOUND   = 30    # bpm — below = cardiac emergency / sensor noise
HR_UPPER_BOUND   = 150   # bpm — above = tachyarrhythmia / sensor noise during sleep

HRV_LOWER_BOUND  = 20    # ms  — below = severe autonomic dysfunction / sensor noise
HRV_UPPER_BOUND  = 200   # ms  — above = likely atrial fibrillation artefact on PPG

SPO2_LOWER_BOUND = 70    # %   — below = near cyanosis, almost certainly sensor error
SPO2_UPPER_BOUND = 100   # %   — above = physically impossible

BR_LOWER_BOUND   = 4     # breaths/min — below = sensor failure
BR_UPPER_BOUND   = 30    # breaths/min — above = sensor artefact / severe pathology


# ─────────────────────────────────────────────
# HELPER (when sudden spikes come in any parameter then instead of giving fixed penalty we will give penalty according to the value (this makes more accurate))
# ─────────────────────────────────────────────

def _exp_decay(value: float, center: float, spread: float) -> float:
    """
    Returns 1.0 when value == center.
    this is used to manage the penalty according to the recorded value of the parameter(if deviation is less penalty will be less and vice versa)
    rather than linear (because it causes huge spikes in sleepscore) exponential works better 
    """
    return math.exp(-abs(value - center) / spread)


# ─────────────────────────────────────────────
# 1. DURATION SCORE  (0–40)
# ─────────────────────────────────────────────

def compute_duration_score(T: float, Topt: float = TOPT_DEFAULT) -> float:
    """
    Scores how close total sleep time (T) is to the optimal target (Topt).
    Linear up to Topt, capped at 40.
    """
    if Topt <= 0:
        return 0.0
    if T <= Topt:
        # Undersleeping — linear ramp up to 40
        return round((T / Topt) * 40.0, 2)
    else:
        # Oversleeping — linear ramp down from 40
        return round(max(0.0, 40.0 - ((T - Topt) / Topt) * 40.0), 2)


# ─────────────────────────────────────────────
# 2. QUALITY SCORE  (0–30)
# ─────────────────────────────────────────────

def compute_quality_score(
    T: float, D: float, R: float, L: float, W: float, TB: float
) -> float:
    """
    Evaluates sleep stage balance, interruptions, and efficiency.

    Parameters:
        T  – total sleep minutes (sum of all sessions, gaps NOT included)
        D  – deep sleep minutes
        R  – REM sleep minutes
        L  – light sleep minutes
        W  – wake minutes (gap between sessions)
        TB – time in bed (first session start → last session end, gaps included)
    """

    if T <= 0:                          # if no sleep
        return 0.0

    total_sleep = min(T, TB) if TB > 0 else T  # caps T at TB if T is impossibly large

    if D + R + L == 0:                 # if no stage data at all but there is sleep time(maybe due to PPG sensor failure)
        return 15.0

    # stage totals don't match T
    stage_total = D + R + L + W
    # if the diff between stage total and T is <10mins it is negligible, otherwise it should be scaled
    if stage_total > 0 and abs(stage_total - total_sleep) > 10:
        scale = total_sleep / stage_total
        D *= scale; R *= scale; L *= scale; W *= scale

    # Deep Sleep Score (0–10) — ideal 15–20% (if it's value is beyond the region it should be scaled with the avg of ideal range which is 18%)
    Deep_pct  = D / total_sleep
    max_deep_deviation = 0.18 if Deep_pct < 0.18 else 0.82
    DeepScore = 10.0 if 0.15 <= Deep_pct <= 0.20 else max(0.0, 10.0 * (1.0 - abs(Deep_pct - 0.18) / max_deep_deviation))

    # REM Score (0–10) — ideal 20–25% if it's value is beyond the region it should be scaled with the avg of ideal range which is 22%)
    REM_pct  = R / total_sleep
    max_rem_deviation = 0.22 if REM_pct < 0.22 else 0.78
    RemScore = 10.0 if 0.20 <= REM_pct <= 0.25 else max(0.0, 10.0 * (1.0 - abs(REM_pct - 0.22) / max_rem_deviation))

    # Wake Score (0–5) — exponential decay, gentler for small wake ratios but if wake time increases gives harsh penalty
    WakeScore = max(0.0, 5.0 * math.exp(-(W / total_sleep) * 4.0))

    # Efficiency Score (0–5)  — linear up to 85% efficiency, capped at 5.0
    if TB <= 0:                        # if TB <=0
        EfficiencyScore = 0.0
    else:
        efficiency=(total_sleep / TB)
        EfficiencyScore = min(5.0, 5.0 * efficiency / 0.85)

    return round(min(30.0, DeepScore + RemScore + WakeScore + EfficiencyScore), 2)


# ─────────────────────────────────────────────
# 3. RECOVERY SCORE  (0–30)
# ─────────────────────────────────────────────

def compute_recovery_score(
    HRavg: float,
    HRV:   float,
    SpO2:  float,
    BR:    float,
) -> float:
    """
    Measures physiological recovery via HR, HRV, SpO2, and breathing rate.

    HRavg and HRV must be computed from readings that fall within
    actual sleep session timestamps only (exclude awake gaps)
    Use preprocess_sessions() to filter correctly before calling this.
    """

    # Heart Rate Score (0–10)
    if HRavg < HR_LOWER_BOUND or HRavg > HR_UPPER_BOUND:
        HRScore = 0.0                              # sensor error
    elif 40 <= HRavg <= 70:
        HRScore = 10.0                             # ideal range = full score
    elif HRavg < 40:
        HRScore = 10.0 * _exp_decay(HRavg, center=40, spread=10)  #using helper for normalising (as HRavg <40 it is very dangerous so harsh penalty)
    else:
        HRScore = 10.0 * _exp_decay(HRavg, center=65, spread=20)  #using helper for normalising (as HRavg >65 it is not good so we give just moderate penalty)
    HRScore = max(0.0, HRScore)

    # HRV Score (0–10) — ideal 40–80 ms
    if HRV < HRV_LOWER_BOUND or HRV > HRV_UPPER_BOUND:
        HRVScore = 0.0                             # sensor error
    elif 40 <= HRV <= 80:
        HRVScore = 10.0                        # ideal range = full score
    else:
        HRVScore = max(0.0, 10.0 * _exp_decay(HRV, center=60.0, spread=30.0))   #using helper for normalising (we don't give harsh penalty as it is based on individual variability)

    # SpO2 Score (0–5)
    if SpO2 > SPO2_UPPER_BOUND or SpO2 < SPO2_LOWER_BOUND:
        SpO2Score = 0.0                            # sensor error
    elif SpO2 >= 96:
        SpO2Score = 5.0                   # 96–100%: normal  / ideal range
    elif SpO2 >= 94:
        SpO2Score = 4.0
    elif SpO2 >= 92:
        SpO2Score = 3.0
    else:
        SpO2Score = 1.0                            # 70–91%: clinically concerning

    # Breathing Rate Score (0–5) — ideal 12–18 br/min
    if BR < BR_LOWER_BOUND or BR > BR_UPPER_BOUND:
        BRScore = 0.0                              # sensor error
    elif 12 <= BR <= 18:
        BRScore = 5.0                              # ideal range = full score
    else:
        if BR < 12:
            deviation     = 12.0 - BR             # distance from lower edge of ideal band
            max_deviation = 12.0 - BR_LOWER_BOUND # max possible = 12 - 4 = 8
        else:
            deviation     = BR - 18.0             # distance from upper edge of ideal band
            max_deviation = BR_UPPER_BOUND - 18.0 # max possible = 30 - 18 = 12
        BRScore = max(0.0, 5.0 * (1.0 - deviation / max_deviation))

    return round(min(30.0, HRScore + HRVScore + SpO2Score + BRScore), 2)


# ─────────────────────────────────────────────
# 4. SESSION PREPROCESSOR
# ─────────────────────────────────────────────

def preprocess_sessions(sessions: list, physio_records: list) -> dict:
    """
    Merges multiple sleep sessions into a single input dict for compute_sleep_score.

    Why this exists:
    YCBT Ring split one night into 2+ sessions with gaps between them.so we manage data accordingly

    Parameters:
        sessions: list of dicts:
            { startTimeMs, endTimeMs, totalMin, deepMin, remMin, lightMin, wakeMin }

        physio_records: list of dicts:
            { timestampMs, metric, value }
            metric values: "heart_rate" | "hrv" | "blood_oxygen" | "breathing_rate"

    Returns:
        dict with keys: T, D, R, L, W, TB, HRavg, HRV, SpO2, BR
        — ready to unpack directly into compute_sleep_score(**result)
    """
    if not sessions:
        return dict(T=0, D=0, R=0, L=0, W=0, TB=0,
                    HRavg=0.0, HRV=0.0, SpO2=0.0, BR=0.0)

    sessions = sorted(sessions, key=lambda s: s["startTimeMs"])

    T = sum(s["totalMin"]  for s in sessions)
    D = sum(s["deepMin"]   for s in sessions)
    R = sum(s["remMin"]    for s in sessions)
    L = sum(s["lightMin"]  for s in sessions)
    W = sum(s["wakeMin"]   for s in sessions)

    TB = (sessions[-1]["endTimeMs"] - sessions[0]["startTimeMs"]) / 60000.0

    # add inter-session gaps to W
    for i in range(len(sessions) - 1):
        gap_min = (sessions[i+1]["startTimeMs"] - sessions[i]["endTimeMs"]) / 60000.0
        if gap_min > 0:
            W += gap_min

    # exclude physio readings that fall in gaps (awake readings)
    def in_session(ts_ms):
        return any(s["startTimeMs"] <= ts_ms <= s["endTimeMs"] for s in sessions)

    def avg(metric):
        vals = [r["value"] for r in physio_records
                if r["metric"] == metric and in_session(r["timestampMs"])]
        return round(sum(vals) / len(vals), 1) if vals else 0.0

    return dict(
        T=T, D=D, R=R, L=L, W=round(W, 1), TB=round(TB, 1),
        HRavg=avg("heart_rate"),
        HRV  =avg("hrv"),
        SpO2 =avg("blood_oxygen"),
        BR   =avg("breathing_rate"),
    )


# ─────────────────────────────────────────────
# 5. FINAL SLEEP SCORE  (0–100)
# ─────────────────────────────────────────────

def compute_sleep_score(
    T: float,
    D: float, R: float, L: float, W: float,
    TB: float,
    HRavg: float,
    HRV:   float,
    SpO2:  float,
    BR:    float,
    Topt:  float = TOPT_DEFAULT,
) -> dict:
    """
    Compute the overall sleep score (0–100).

    For single-session data  → pass values directly.
    For multi-session data   → use preprocess_sessions() first, then:
        result = compute_sleep_score(**preprocess_sessions(sessions, physio_records))
    """
    if T <= 0:
        return {"SleepScore": 0, "DurationScore": 0, "QualityScore": 0,
                "RecoveryScore": 0, "note": "No sleep detected."}

    d = compute_duration_score(T, Topt)
    q = compute_quality_score(T, D, R, L, W, TB)
    r = compute_recovery_score(HRavg, HRV, SpO2, BR)
    total = round(min(100.0, d + q + r), 2)

    return {
        "SleepScore":    total,
        "Grade":         "Excellent" if total >= 90 else "Good" if total >= 75 else "Average" if total >= 60 else "Poor",
        "DurationScore": d,
        "QualityScore":  q,
        "RecoveryScore": r,
    }


# ─────────────────────────────────────────────
# 6. INTERACTIVE INPUT
# ─────────────────────────────────────────────

if __name__ == "__main__":
    print("\n" + "=" * 64)
    print("SLEEP SCORE CALCULATOR")
    print("=" * 64)

    try:
        T  = float(input("\nTotal sleep time (minutes): "))
        D  = float(input("Deep sleep (minutes): "))
        R  = float(input("REM sleep (minutes): "))
        L  = float(input("Light sleep (minutes): "))
        W  = float(input("Wake time in minutes (include gaps between sessions): "))
        TB = float(input("Time in bed (minutes): "))

        print("\nPhysiological metrics (from ring):")
        HRavg = float(input("Avg heart rate during sleep (bpm): "))
        HRV   = float(input("Avg HRV during sleep (ms): "))
        SpO2  = float(input("Avg SpO2 (%): "))
        BR    = float(input("Avg breathing rate (br/min): "))
        Topt  = float(input("\nOptimal sleep duration in minutes [default 480]: ") or 480)

        result = compute_sleep_score(
            T=T, D=D, R=R, L=L, W=W, TB=TB,
            HRavg=HRavg, HRV=HRV, SpO2=SpO2, BR=BR, Topt=Topt,
        )

        print("\n" + "=" * 64)
        print(f"Sleep Score:  {result['SleepScore']}/100  ({result.get('Grade', result.get('note'))})")
        print(f"  Duration:   {result.get('DurationScore', 0)}/40")
        print(f"  Quality:    {result.get('QualityScore', 0)}/30")
        print(f"  Recovery:   {result.get('RecoveryScore', 0)}/30")
        print("=" * 64 + "\n")

    except ValueError:
        print("\nError: please enter numeric values.")
    except KeyboardInterrupt:
        print("\nExited.")
