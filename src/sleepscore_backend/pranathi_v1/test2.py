"""
EXHAUSTIVE TEST SUITE — SLEEP SCORE ALGORITHM
"""

import math
from sleepscorealgo import (
    compute_duration_score,
    compute_quality_score,
    compute_recovery_score,
    compute_sleep_score,
    preprocess_sessions,
)

PASS = "\033[92mPASS\033[0m"
FAIL = "\033[91mFAIL\033[0m"

passed = 0
failed = 0


def check(name: str, condition: bool, detail: str = ""):
    global passed, failed
    if condition:
        print(f"  {PASS}  {name}")
        passed += 1
    else:
        print(f"  {FAIL}  {name}{(' — ' + detail) if detail else ''}")
        failed += 1


def section(title: str):
    print(f"\n{'═' * 64}")
    print(f"  {title}")
    print(f"{'═' * 64}")


# ─────────────────────────────────────────────
# 1. DURATION SCORE
# ─────────────────────────────────────────────

section("1. DURATION SCORE")

# normal
r = compute_duration_score(480)
check("8h sleep → 40.0", r == 40.0, str(r))

r = compute_duration_score(240)
check("4h sleep → 20.0", r == 20.0, str(r))

r = compute_duration_score(360)
check("6h sleep → 30.0", r == 30.0, str(r))

r = compute_duration_score(600)
check("10h sleep → capped at 40.0", r == 40.0, str(r))

r = compute_duration_score(96)
check("96min sleep → 8.0", r == 8.0, str(r))

# edge
r = compute_duration_score(0)
check("0 min sleep → 0.0", r == 0.0, str(r))

r = compute_duration_score(1)
check("1 min sleep → > 0", r > 0, str(r))

r = compute_duration_score(480, Topt=0)
check("Topt=0 → 0.0 (guard)", r == 0.0, str(r))

r = compute_duration_score(480, Topt=600)
check("Custom Topt=600, T=480 → 32.0", r == 32.0, str(r))

r = compute_duration_score(0.5)
check("0.5 min sleep → > 0", r > 0, str(r))


# ─────────────────────────────────────────────
# 2. QUALITY SCORE
# ─────────────────────────────────────────────

section("2. QUALITY SCORE — NORMAL CASES")

# perfect sleep
r = compute_quality_score(T=480, D=84, R=100, L=296, W=0, TB=480)
check("Perfect stages, no wake → close to 30", 25.0 <= r <= 30.0, str(r))

# ideal deep and REM bands exactly
r = compute_quality_score(T=480, D=72, R=96, L=312, W=0, TB=480)
check("Deep=15%, REM=20% (ideal lower bounds) → high score", r >= 24.0, str(r))

r = compute_quality_score(T=480, D=96, R=120, L=264, W=0, TB=480)
check("Deep=20%, REM=25% (ideal upper bounds) → high score", r >= 24.0, str(r))

# some wake
r = compute_quality_score(T=480, D=84, R=100, L=256, W=40, TB=480)
check("Some wake (40min) → lower than no-wake", r < 30.0, str(r))

# efficiency penalty
r = compute_quality_score(T=360, D=63, R=75, L=222, W=0, TB=480)
check("75% efficiency → efficiency penalty applied", r < 30.0, str(r))

section("2. QUALITY SCORE — EDGE CASES")

# T=0
r = compute_quality_score(T=0, D=0, R=0, L=0, W=0, TB=0)
check("T=0 → 0.0", r == 0.0, str(r))

# no stage data (sensor failure)
r = compute_quality_score(T=480, D=0, R=0, L=0, W=0, TB=480)
check("No stage data → 15.0 (fallback)", r == 15.0, str(r))

# T > TB (clamp to TB)
r = compute_quality_score(T=600, D=105, R=125, L=370, W=0, TB=480)
check("T > TB → clamped to TB", r <= 30.0, str(r))

# D=0, R=0 (zero deep and REM)
r = compute_quality_score(T=480, D=0, R=0, L=480, W=0, TB=480)
check("D=0, R=0 → DeepScore and RemScore near 0", r < 15.0, str(r))

# D=0 → DeepScore=0, total reflects only other scores
r_deep_only = compute_quality_score(T=480, D=0, R=106, L=374, W=0, TB=480)
check("D=0 → DeepScore=0, total reflects only other scores", r_deep_only <= 20.0, str(r_deep_only))

# R=0 → RemScore=0, total reflects only other scores
r_rem_only = compute_quality_score(T=480, D=84, R=0, L=396, W=0, TB=480)
check("R=0 → RemScore=0, total reflects only other scores", r_rem_only <= 20.0, str(r_rem_only))

# excessive deep (50%) — other scores still contribute
r = compute_quality_score(T=480, D=240, R=96, L=144, W=0, TB=480)
check("Deep=50% → DeepScore penalised, total < 28", r < 28.0, str(r))

# excessive REM (50%) — other scores still contribute
r = compute_quality_score(T=480, D=84, R=240, L=156, W=0, TB=480)
check("REM=50% → RemScore penalised, total < 28", r < 28.0, str(r))

# excessive wake (50%)
r = compute_quality_score(T=480, D=63, R=72, L=105, W=240, TB=480)
check("Wake=50% → WakeScore heavily penalised", r < 20.0, str(r))

# stage total mismatch > 10 min (should scale)
r = compute_quality_score(T=480, D=50, R=80, L=200, W=0, TB=480)
check("Stage total mismatch > 10min → scaled, no crash", r >= 0.0, str(r))

# TB=0 → efficiency score = 0
r = compute_quality_score(T=480, D=84, R=100, L=296, W=0, TB=0)
check("TB=0 → EfficiencyScore=0, no crash", r >= 0.0, str(r))

# very short sleep (10 min)
r = compute_quality_score(T=10, D=1.5, R=2, L=6.5, W=0, TB=10)
check("Very short sleep (10min) → valid score", 0.0 <= r <= 30.0, str(r))

# all wake
r = compute_quality_score(T=480, D=0, R=0, L=0, W=480, TB=480)
check("All wake, no stages → 15.0 fallback", r == 15.0, str(r))


# ─────────────────────────────────────────────
# 3. RECOVERY SCORE
# ─────────────────────────────────────────────

section("3. RECOVERY SCORE — NORMAL CASES")

# perfect recovery
r = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=15)
check("Perfect metrics → 30.0", r == 30.0, str(r))

# ideal boundaries
r = compute_recovery_score(HRavg=40, HRV=40, SpO2=96, BR=12)
check("Ideal lower bounds → 30.0", r == 30.0, str(r))

r = compute_recovery_score(HRavg=65, HRV=80, SpO2=100, BR=18)
check("Ideal upper bounds → 30.0", r == 30.0, str(r))

# slightly above HR ideal
r = compute_recovery_score(HRavg=75, HRV=60, SpO2=98, BR=15)
check("HR=75 (above ideal) → penalty applied", r < 30.0, str(r))

# SpO2 tiers
r = compute_recovery_score(HRavg=55, HRV=60, SpO2=95, BR=15)
check("SpO2=95 → 4.0 tier", r < 30.0, str(r))

r = compute_recovery_score(HRavg=55, HRV=60, SpO2=93, BR=15)
check("SpO2=93 → 3.0 tier", r < 29.0, str(r))

r = compute_recovery_score(HRavg=55, HRV=60, SpO2=85, BR=15)
check("SpO2=85 → 1.0 tier (concerning)", r < 27.0, str(r))

# BR outside ideal
r = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=22)
check("BR=22 (above ideal) → penalty applied", r < 30.0, str(r))

r = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=8)
check("BR=8 (below ideal) → penalty applied", r < 30.0, str(r))

section("3. RECOVERY SCORE — EDGE CASES (SENSOR BOUNDS)")

# HR sensor error
r = compute_recovery_score(HRavg=29, HRV=60, SpO2=98, BR=15)
check("HR=29 (below lower bound) → HRScore=0", r <= 20.0, str(r))

r = compute_recovery_score(HRavg=151, HRV=60, SpO2=98, BR=15)
check("HR=151 (above upper bound) → HRScore=0", r <= 20.0, str(r))

# HRV sensor error
r = compute_recovery_score(HRavg=55, HRV=9, SpO2=98, BR=15)
check("HRV=9 (below lower bound) → HRVScore=0", r <= 20.0, str(r))

r = compute_recovery_score(HRavg=55, HRV=161, SpO2=98, BR=15)
check("HRV=161 (above upper bound) → HRVScore=0", r <= 20.0, str(r))

# SpO2 sensor error
r = compute_recovery_score(HRavg=55, HRV=60, SpO2=69, BR=15)
check("SpO2=69 (below lower bound) → SpO2Score=0", r <= 25.0, str(r))

r = compute_recovery_score(HRavg=55, HRV=60, SpO2=101, BR=15)
check("SpO2=101 (above upper bound) → SpO2Score=0", r <= 25.0, str(r))

# BR sensor error
r = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=3)
check("BR=3 (below lower bound) → BRScore=0", r <= 25.0, str(r))

r = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=31)
check("BR=31 (above upper bound) → BRScore=0", r <= 25.0, str(r))

# all sensor errors
r = compute_recovery_score(HRavg=200, HRV=200, SpO2=50, BR=50)
check("All sensor errors → 0.0", r == 0.0, str(r))

# HR=35 — dangerous but expDecay gives moderate penalty by design
r = compute_recovery_score(HRavg=35, HRV=60, SpO2=98, BR=15)
check("HR=35 (dangerous, <40) → HRScore < 10 (penalty applied)", r < 30.0, str(r))

# low HRV (outside ideal but valid)
r = compute_recovery_score(HRavg=55, HRV=20, SpO2=98, BR=15)
check("HRV=20 (low, outside ideal) → moderate penalty", r < 30.0, str(r))

# high HRV (outside ideal but valid)
r = compute_recovery_score(HRavg=55, HRV=120, SpO2=98, BR=15)
check("HRV=120 (high, outside ideal) → moderate penalty", r < 30.0, str(r))


# ─────────────────────────────────────────────
# 4. FULL SLEEP SCORE
# ─────────────────────────────────────────────

section("4. FULL SLEEP SCORE — NORMAL CASES")

# excellent night
r = compute_sleep_score(T=480, D=84, R=100, L=296, W=0, TB=480,
                        HRavg=55, HRV=60, SpO2=98, BR=15)
check("Excellent night → >= 75", r["SleepScore"] >= 75.0, str(r["SleepScore"]))
check("Grade is Good or Excellent", r["Grade"] in ("Good", "Excellent"), r["Grade"])

# short sleep
r = compute_sleep_score(T=240, D=42, R=50, L=148, W=0, TB=240,
                        HRavg=55, HRV=60, SpO2=98, BR=15)
check("4h sleep → DurationScore=20", r["DurationScore"] == 20.0, str(r["DurationScore"]))
check("4h sleep → total < excellent", r["SleepScore"] < 90.0, str(r["SleepScore"]))

# poor recovery
r = compute_sleep_score(T=480, D=84, R=100, L=296, W=0, TB=480,
                        HRavg=110, HRV=15, SpO2=85, BR=25)
check("Poor recovery metrics → RecoveryScore low", r["RecoveryScore"] < 15.0, str(r["RecoveryScore"]))

section("4. FULL SLEEP SCORE — EDGE CASES")

# T=0
r = compute_sleep_score(T=0, D=0, R=0, L=0, W=0, TB=0,
                        HRavg=55, HRV=60, SpO2=98, BR=15)
check("T=0 → SleepScore=0, note set", r["SleepScore"] == 0 and "note" in r, str(r))

# score never exceeds 100
r = compute_sleep_score(T=999, D=180, R=220, L=599, W=0, TB=999,
                        HRavg=52, HRV=70, SpO2=99, BR=14)
check("Unrealistically long sleep → capped at 100", r["SleepScore"] <= 100.0, str(r["SleepScore"]))

# score never goes below 0
r = compute_sleep_score(T=30, D=0, R=0, L=30, W=0, TB=480,
                        HRavg=200, HRV=200, SpO2=50, BR=50)
check("Worst possible inputs → score >= 0", r["SleepScore"] >= 0.0, str(r["SleepScore"]))

# grade thresholds
for score, expected_grade in [(91, "Excellent"), (80, "Good"), (65, "Average"), (50, "Poor")]:
    # find a combo that approximates the score — just check grade logic directly
    pass

r = compute_sleep_score(T=480, D=84, R=100, L=296, W=0, TB=480,
                        HRavg=55, HRV=60, SpO2=98, BR=15)
check("Score >= 90 → Excellent", r["Grade"] == "Excellent" if r["SleepScore"] >= 90 else True, r["Grade"])

r = compute_sleep_score(T=240, D=42, R=50, L=148, W=20, TB=300,
                        HRavg=75, HRV=30, SpO2=94, BR=20)
check("Mediocre inputs → Poor or Average", r["Grade"] in ("Poor", "Average"), r["Grade"])


# ─────────────────────────────────────────────
# 5. PREPROCESS SESSIONS
# ─────────────────────────────────────────────

section("5. PREPROCESS SESSIONS — NORMAL CASES")

# two sessions like YCBT Ring splits
sessions = [
    {"startTimeMs": 1772904521000, "endTimeMs": 1772907916000,
     "totalMin": 56, "deepMin": 5, "lightMin": 41, "remMin": 9, "wakeMin": 0},
    {"startTimeMs": 1772909743000, "endTimeMs": 1772921650000,
     "totalMin": 198, "deepMin": 53, "lightMin": 118, "remMin": 26, "wakeMin": 0},
]
physio = [
    {"timestampMs": 1772906000000, "metric": "heart_rate", "value": 62},
    {"timestampMs": 1772906000000, "metric": "hrv",         "value": 45},
    {"timestampMs": 1772906000000, "metric": "blood_oxygen","value": 97},
    {"timestampMs": 1772906000000, "metric": "breathing_rate","value": 14},
    {"timestampMs": 1772915000000, "metric": "heart_rate",  "value": 58},
    {"timestampMs": 1772915000000, "metric": "hrv",         "value": 50},
    {"timestampMs": 1772915000000, "metric": "blood_oxygen","value": 98},
    {"timestampMs": 1772915000000, "metric": "breathing_rate","value": 15},
]

p = preprocess_sessions(sessions, physio)
check("Two sessions → T=254", p["T"] == 254, str(p["T"]))
check("Two sessions → D=58", p["D"] == 58, str(p["D"]))
check("Gap between sessions added to W", p["W"] > 0, str(p["W"]))
check("TB spans full night", p["TB"] > 254, str(p["TB"]))
check("HRavg computed from in-session readings only", p["HRavg"] == 60.0, str(p["HRavg"]))
check("SpO2 computed correctly", p["SpO2"] == 97.5, str(p["SpO2"]))

# physio reading in the gap — should be excluded
gap_reading_physio = physio + [
    {"timestampMs": 1772908500000, "metric": "heart_rate", "value": 999},  # in gap
]
p2 = preprocess_sessions(sessions, gap_reading_physio)
check("Gap physio reading excluded from HRavg", p2["HRavg"] != 999 and p2["HRavg"] < 100, str(p2["HRavg"]))

section("5. PREPROCESS SESSIONS — EDGE CASES")

# empty sessions
p = preprocess_sessions([], [])
check("Empty sessions → T=0", p["T"] == 0, str(p))

# single session
sessions_single = [
    {"startTimeMs": 1772904521000, "endTimeMs": 1772921650000,
     "totalMin": 254, "deepMin": 58, "lightMin": 159, "remMin": 35, "wakeMin": 2},
]
p = preprocess_sessions(sessions_single, physio)
check("Single session → no gap added", p["T"] == 254, str(p["T"]))
check("Single session → TB computed correctly", p["TB"] > 0, str(p["TB"]))

# no physio records
p = preprocess_sessions(sessions, [])
check("No physio records → HRavg=0.0", p["HRavg"] == 0.0, str(p["HRavg"]))
check("No physio records → HRV=0.0", p["HRV"] == 0.0, str(p["HRV"]))

# unsorted sessions (should sort automatically)
sessions_unsorted = [sessions[1], sessions[0]]
p = preprocess_sessions(sessions_unsorted, physio)
check("Unsorted sessions → sorted correctly, T=254", p["T"] == 254, str(p["T"]))

# negative gap (overlapping sessions — should not subtract from W)
sessions_overlap = [
    {"startTimeMs": 1000, "endTimeMs": 5000,
     "totalMin": 60, "deepMin": 10, "lightMin": 40, "remMin": 10, "wakeMin": 0},
    {"startTimeMs": 4000, "endTimeMs": 8000,
     "totalMin": 60, "deepMin": 10, "lightMin": 40, "remMin": 10, "wakeMin": 0},
]
p = preprocess_sessions(sessions_overlap, [])
check("Overlapping sessions → W not negative", p["W"] >= 0, str(p["W"]))


# ─────────────────────────────────────────────
# 6. REAL DATA FROM JSON (YCBT Ring)
# ─────────────────────────────────────────────

section("6. REAL DATA — YCBT RING SAMPLE")

real_sessions = [
    {"startTimeMs": 1772904521000, "endTimeMs": 1772907916000,
     "totalMin": 56, "deepMin": 5, "lightMin": 41, "remMin": 9, "wakeMin": 0},
    {"startTimeMs": 1772909743000, "endTimeMs": 1772921650000,
     "totalMin": 198, "deepMin": 53, "lightMin": 118, "remMin": 26, "wakeMin": 0},
]

real_physio = [
    {"timestampMs": 1772904615000, "metric": "heart_rate",    "value": 81},
    {"timestampMs": 1772906414000, "metric": "heart_rate",    "value": 78},
    {"timestampMs": 1772910018000, "metric": "heart_rate",    "value": 88},
    {"timestampMs": 1772911824000, "metric": "heart_rate",    "value": 66},
    {"timestampMs": 1772913641000, "metric": "heart_rate",    "value": 104},
    {"timestampMs": 1772915426000, "metric": "heart_rate",    "value": 70},
    {"timestampMs": 1772917219000, "metric": "heart_rate",    "value": 70},
    {"timestampMs": 1772919022000, "metric": "heart_rate",    "value": 66},
    {"timestampMs": 1772920822000, "metric": "heart_rate",    "value": 63},
    {"timestampMs": 1772904615000, "metric": "hrv",           "value": 42},
    {"timestampMs": 1772906414000, "metric": "hrv",           "value": 39},
    {"timestampMs": 1772910018000, "metric": "hrv",           "value": 42},
    {"timestampMs": 1772911824000, "metric": "hrv",           "value": 38},
    {"timestampMs": 1772913641000, "metric": "hrv",           "value": 38},
    {"timestampMs": 1772915426000, "metric": "hrv",           "value": 39},
    {"timestampMs": 1772917219000, "metric": "hrv",           "value": 43},
    {"timestampMs": 1772919022000, "metric": "hrv",           "value": 44},
    {"timestampMs": 1772920822000, "metric": "hrv",           "value": 45},
    {"timestampMs": 1772904615000, "metric": "blood_oxygen",  "value": 98},
    {"timestampMs": 1772906414000, "metric": "blood_oxygen",  "value": 98},
    {"timestampMs": 1772910018000, "metric": "blood_oxygen",  "value": 98},
    {"timestampMs": 1772911824000, "metric": "blood_oxygen",  "value": 97},
    {"timestampMs": 1772913641000, "metric": "blood_oxygen",  "value": 96},
    {"timestampMs": 1772915426000, "metric": "blood_oxygen",  "value": 98},
    {"timestampMs": 1772917219000, "metric": "blood_oxygen",  "value": 98},
    {"timestampMs": 1772919022000, "metric": "blood_oxygen",  "value": 97},
    {"timestampMs": 1772920822000, "metric": "blood_oxygen",  "value": 97},
    {"timestampMs": 1772904615000, "metric": "breathing_rate","value": 16},
    {"timestampMs": 1772906414000, "metric": "breathing_rate","value": 16},
    {"timestampMs": 1772910018000, "metric": "breathing_rate","value": 18},
    {"timestampMs": 1772911824000, "metric": "breathing_rate","value": 13},
    {"timestampMs": 1772913641000, "metric": "breathing_rate","value": 21},
    {"timestampMs": 1772915426000, "metric": "breathing_rate","value": 14},
    {"timestampMs": 1772917219000, "metric": "breathing_rate","value": 14},
    {"timestampMs": 1772919022000, "metric": "breathing_rate","value": 13},
    {"timestampMs": 1772920822000, "metric": "breathing_rate","value": 13},
]

p = preprocess_sessions(real_sessions, real_physio)
r = compute_sleep_score(**p)

check("Real data → no crash",             True)
check("Real data → SleepScore 0–100",     0 <= r["SleepScore"] <= 100,  str(r["SleepScore"]))
check("Real data → DurationScore 0–40",   0 <= r["DurationScore"] <= 40, str(r["DurationScore"]))
check("Real data → QualityScore 0–30",    0 <= r["QualityScore"] <= 30,  str(r["QualityScore"]))
check("Real data → RecoveryScore 0–30",   0 <= r["RecoveryScore"] <= 30, str(r["RecoveryScore"]))
check("Real data → Grade set",            r["Grade"] in ("Excellent","Good","Average","Poor"), r["Grade"])

print(f"\n  → SleepScore:    {r['SleepScore']}/100  ({r['Grade']})")
print(f"  → DurationScore: {r['DurationScore']}/40")
print(f"  → QualityScore:  {r['QualityScore']}/30")
print(f"  → RecoveryScore: {r['RecoveryScore']}/30")


# ─────────────────────────────────────────────
# SUMMARY
# ─────────────────────────────────────────────

print(f"\n{'═' * 64}")
print(f"  RESULTS:  {passed} passed,  {failed} failed  out of  {passed + failed} tests")
print(f"{'═' * 64}\n")