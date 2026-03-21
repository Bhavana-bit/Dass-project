"""
EXHAUSTIVE TEST SUITE — SLEEP SCORE ALGORITHM (v2)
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

section("1. DURATION SCORE — NORMAL")

r = compute_duration_score(480)
check("8h → 40.0", r == 40.0, str(r))

r = compute_duration_score(240)
check("4h → 20.0", r == 20.0, str(r))

r = compute_duration_score(360)
check("6h → 30.0", r == 30.0, str(r))

r = compute_duration_score(120)
check("2h → 10.0", r == 10.0, str(r))

r = compute_duration_score(96)
check("96min → 8.0", r == 8.0, str(r))

r = compute_duration_score(420)
check("7h → 35.0", r == 35.0, str(r))

r = compute_duration_score(480, Topt=600)
check("T=480 Topt=600 → 32.0", r == 32.0, str(r))

r = compute_duration_score(300, Topt=400)
check("T=300 Topt=400 → 30.0", r == 30.0, str(r))

section("1. DURATION SCORE — EDGE")

r = compute_duration_score(0)
check("T=0 → 0.0", r == 0.0, str(r))

r = compute_duration_score(0.1)
check("T=0.1 → > 0", r > 0, str(r))

r = compute_duration_score(600)
check("T=600 (over optimal) → capped at 40.0", r == 40.0, str(r))

r = compute_duration_score(9999)
check("T=9999 (extreme) → capped at 40.0", r == 40.0, str(r))

r = compute_duration_score(480, Topt=0)
check("Topt=0 → 0.0 (guard)", r == 0.0, str(r))

r = compute_duration_score(480, Topt=-1)
check("Topt=-1 → 0.0 (guard)", r == 0.0, str(r))

r = compute_duration_score(479)
check("T=479 (1 min under optimal) → < 40.0", r < 40.0, str(r))

r = compute_duration_score(481)
check("T=481 (1 min over optimal) → 40.0 (capped)", r == 40.0, str(r))

# linearity check
r1 = compute_duration_score(240)
r2 = compute_duration_score(480)
check("Duration is linear: 480min = 2x 240min", abs(r2 - 2 * r1) < 0.01, f"{r2} vs 2*{r1}")

# rounding check
r = compute_duration_score(100)
check("Result rounded to 2dp", r == round(r, 2), str(r))


# ─────────────────────────────────────────────
# 2. QUALITY SCORE
# ─────────────────────────────────────────────

section("2. QUALITY SCORE — NORMAL")

r = compute_quality_score(T=480, D=84, R=100, L=296, W=0, TB=480)
check("Ideal stages no wake → >= 25", r >= 25.0, str(r))

r = compute_quality_score(T=480, D=72, R=96, L=312, W=0, TB=480)
check("Deep=15% REM=20% (lower ideal bounds) → >= 24", r >= 24.0, str(r))

r = compute_quality_score(T=480, D=96, R=120, L=264, W=0, TB=480)
check("Deep=20% REM=25% (upper ideal bounds) → >= 24", r >= 24.0, str(r))

r = compute_quality_score(T=480, D=86, R=110, L=284, W=0, TB=480)
check("Deep=18% REM=23% (midpoint ideal) → >= 27", r >= 27.0, str(r))

r_no_wake = compute_quality_score(T=480, D=84, R=100, L=296, W=0, TB=480)
r_wake    = compute_quality_score(T=480, D=84, R=100, L=256, W=40, TB=480)
check("Wake=40min scores lower than no wake", r_wake < r_no_wake, f"{r_wake} vs {r_no_wake}")

r_full_eff = compute_quality_score(T=480, D=84, R=100, L=296, W=0, TB=480)
r_low_eff  = compute_quality_score(T=360, D=63, R=75, L=222, W=0, TB=480)
check("75% efficiency scores lower than 100%", r_low_eff < r_full_eff, f"{r_low_eff} vs {r_full_eff}")

# wake score decay
r_w10  = compute_quality_score(T=480, D=84, R=100, L=286, W=10,  TB=480)
r_w60  = compute_quality_score(T=480, D=84, R=100, L=236, W=60,  TB=480)
r_w120 = compute_quality_score(T=480, D=84, R=100, L=176, W=120, TB=480)
check("Wake decay: W=10 > W=60 > W=120", r_w10 > r_w60 > r_w120,
      f"{r_w10} > {r_w60} > {r_w120}")

section("2. QUALITY SCORE — EDGE")

r = compute_quality_score(T=0, D=0, R=0, L=0, W=0, TB=0)
check("T=0 → 0.0", r == 0.0, str(r))

r = compute_quality_score(T=480, D=0, R=0, L=0, W=0, TB=480)
check("No stage data → 15.0 fallback", r == 15.0, str(r))

r = compute_quality_score(T=600, D=105, R=125, L=370, W=0, TB=480)
check("T > TB → clamped, no crash", 0 <= r <= 30.0, str(r))

r = compute_quality_score(T=480, D=0, R=0, L=480, W=0, TB=480)
check("D=0 R=0 all light → deep+rem scores near 0", r < 15.0, str(r))

# old bug: D=0 must not give inflated DeepScore
r = compute_quality_score(T=480, D=0, R=106, L=374, W=0, TB=480)
check("D=0 → DeepScore=0 (old bug check)", r <= 20.0, str(r))

# old bug: R=0 must not give inflated RemScore
r = compute_quality_score(T=480, D=84, R=0, L=396, W=0, TB=480)
check("R=0 → RemScore=0 (old bug check)", r <= 20.0, str(r))

r = compute_quality_score(T=480, D=240, R=96, L=144, W=0, TB=480)
check("Deep=50% → penalised, total < 28", r < 28.0, str(r))

r = compute_quality_score(T=480, D=84, R=240, L=156, W=0, TB=480)
check("REM=50% → penalised, total < 28", r < 28.0, str(r))

r = compute_quality_score(T=480, D=480, R=0, L=0, W=0, TB=480)
check("Deep=100% → heavily penalised", r < 20.0, str(r))

r = compute_quality_score(T=480, D=0, R=480, L=0, W=0, TB=480)
check("REM=100% → heavily penalised", r < 20.0, str(r))

r = compute_quality_score(T=480, D=84, R=100, L=56, W=240, TB=480)
check("Wake=50% → WakeScore heavily penalised", r < 20.0, str(r))

r = compute_quality_score(T=480, D=84, R=100, L=296, W=0, TB=0)
check("TB=0 → EfficiencyScore=0, no crash", 0 <= r <= 30.0, str(r))

r = compute_quality_score(T=10, D=1.5, R=2, L=6.5, W=0, TB=10)
check("Very short sleep 10min → valid 0–30", 0 <= r <= 30.0, str(r))

r = compute_quality_score(T=1, D=0.15, R=0.2, L=0.65, W=0, TB=1)
check("1 min sleep → valid 0–30, no crash", 0 <= r <= 30.0, str(r))

# stage total mismatch scaling
r = compute_quality_score(T=480, D=40, R=60, L=150, W=0, TB=480)
check("Stage total << T (mismatch) → scaled, valid score", 0 <= r <= 30.0, str(r))

r = compute_quality_score(T=480, D=120, R=150, L=400, W=0, TB=480)
check("Stage total >> T (mismatch) → scaled, valid score", 0 <= r <= 30.0, str(r))

# result always in range
for d, rem, l, w in [(0,0,480,0),(480,0,0,0),(0,480,0,0),(84,100,256,40),(120,130,130,100)]:
    r = compute_quality_score(T=480, D=d, R=rem, L=l, W=w, TB=480)
    check(f"Always in 0–30: D={d} R={rem} L={l} W={w}", 0 <= r <= 30.0, str(r))

# rounding check
r = compute_quality_score(T=480, D=84, R=100, L=296, W=0, TB=480)
check("Result rounded to 2dp", r == round(r, 2), str(r))


# ─────────────────────────────────────────────
# 3. RECOVERY SCORE
# ─────────────────────────────────────────────

section("3. RECOVERY SCORE — NORMAL")

r = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=15)
check("Perfect metrics → 30.0", r == 30.0, str(r))

r = compute_recovery_score(HRavg=40, HRV=40, SpO2=96, BR=12)
check("Ideal lower bounds → 30.0", r == 30.0, str(r))

r = compute_recovery_score(HRavg=65, HRV=80, SpO2=100, BR=18)
check("Ideal upper bounds → 30.0", r == 30.0, str(r))

r = compute_recovery_score(HRavg=52, HRV=55, SpO2=99, BR=14)
check("Typical good sleeper → 30.0", r == 30.0, str(r))

# HR above ideal — penalty increases with distance
r_66 = compute_recovery_score(HRavg=66, HRV=60, SpO2=98, BR=15)
r_75 = compute_recovery_score(HRavg=75, HRV=60, SpO2=98, BR=15)
r_90 = compute_recovery_score(HRavg=90, HRV=60, SpO2=98, BR=15)
check("HR penalty increases: 66 > 75 > 90", r_66 > r_75 > r_90,
      f"{r_66} > {r_75} > {r_90}")

# HRV outside ideal
r_hrv30 = compute_recovery_score(HRavg=55, HRV=30, SpO2=98, BR=15)
r_hrv15 = compute_recovery_score(HRavg=55, HRV=15, SpO2=98, BR=15)
check("Lower HRV → lower score: HRV=30 > HRV=15", r_hrv30 > r_hrv15,
      f"{r_hrv30} > {r_hrv15}")

# SpO2 tiers
r = compute_recovery_score(HRavg=55, HRV=60, SpO2=99, BR=15)
check("SpO2=99 → 5.0 tier", r == 30.0, str(r))

r96 = compute_recovery_score(HRavg=55, HRV=60, SpO2=96, BR=15)
r95 = compute_recovery_score(HRavg=55, HRV=60, SpO2=95, BR=15)
r94 = compute_recovery_score(HRavg=55, HRV=60, SpO2=94, BR=15)
r93 = compute_recovery_score(HRavg=55, HRV=60, SpO2=93, BR=15)
r92 = compute_recovery_score(HRavg=55, HRV=60, SpO2=92, BR=15)
r85 = compute_recovery_score(HRavg=55, HRV=60, SpO2=85, BR=15)
check("SpO2 tiers descend: 96>95>=94>93>=92>85",
      r96 > r95 >= r94 > r93 >= r92 > r85,
      f"{r96}>{r95}>={r94}>{r93}>={r92}>{r85}")

# BR penalty
r_br11 = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=11)
r_br8  = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=8)
r_br5  = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=5)
check("BR further from ideal → lower score: 11 > 8 > 5",
      r_br11 > r_br8 > r_br5, f"{r_br11} > {r_br8} > {r_br5}")

r_br20 = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=20)
r_br24 = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=24)
r_br28 = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=28)
check("BR above ideal penalty: 20 > 24 > 28",
      r_br20 > r_br24 > r_br28, f"{r_br20} > {r_br24} > {r_br28}")

section("3. RECOVERY SCORE — SENSOR BOUNDS")

r = compute_recovery_score(HRavg=29,  HRV=60,  SpO2=98,  BR=15)
check("HR=29 (below bound) → HRScore=0", r <= 20.0, str(r))

r = compute_recovery_score(HRavg=151, HRV=60,  SpO2=98,  BR=15)
check("HR=151 (above bound) → HRScore=0", r <= 20.0, str(r))

r = compute_recovery_score(HRavg=55,  HRV=9,   SpO2=98,  BR=15)
check("HRV=9 (below bound) → HRVScore=0", r <= 20.0, str(r))

r = compute_recovery_score(HRavg=55,  HRV=161, SpO2=98,  BR=15)
check("HRV=161 (above bound) → HRVScore=0", r <= 20.0, str(r))

r = compute_recovery_score(HRavg=55,  HRV=60,  SpO2=69,  BR=15)
check("SpO2=69 (below bound) → SpO2Score=0", r <= 25.0, str(r))

r = compute_recovery_score(HRavg=55,  HRV=60,  SpO2=101, BR=15)
check("SpO2=101 (above bound) → SpO2Score=0", r <= 25.0, str(r))

r = compute_recovery_score(HRavg=55,  HRV=60,  SpO2=98,  BR=3)
check("BR=3 (below bound) → BRScore=0", r <= 25.0, str(r))

r = compute_recovery_score(HRavg=55,  HRV=60,  SpO2=98,  BR=31)
check("BR=31 (above bound) → BRScore=0", r <= 25.0, str(r))

r = compute_recovery_score(HRavg=200, HRV=200, SpO2=50,  BR=50)
check("All sensor errors → 0.0", r == 0.0, str(r))

# boundary values exactly at bounds
r = compute_recovery_score(HRavg=30, HRV=60, SpO2=98, BR=15)
check("HR=30 (exactly at lower bound) → 0.0 HRScore", r <= 20.0, str(r))

r = compute_recovery_score(HRavg=150, HRV=60, SpO2=98, BR=15)
check("HR=150 (exactly at upper bound) → 0.0 HRScore", r <= 20.0, str(r))

r = compute_recovery_score(HRavg=55, HRV=10, SpO2=98, BR=15)
check("HRV=10 (exactly at lower bound) → 0.0 HRVScore", r <= 20.0, str(r))

r = compute_recovery_score(HRavg=55, HRV=160, SpO2=98, BR=15)
check("HRV=160 (exactly at upper bound) → 0.0 HRVScore", r <= 20.0, str(r))

r = compute_recovery_score(HRavg=55, HRV=60, SpO2=70, BR=15)
check("SpO2=70 (exactly at lower bound) → 0.0 SpO2Score", r <= 25.0, str(r))

r = compute_recovery_score(HRavg=55, HRV=60, SpO2=100, BR=15)
check("SpO2=100 (exactly at upper bound) → full score", r == 30.0, str(r))

r = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=4)
check("BR=4 (exactly at lower bound) → 0.0 BRScore", r <= 25.0, str(r))

r = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=30)
check("BR=30 (exactly at upper bound) → 0.0 BRScore", r <= 25.0, str(r))

section("3. RECOVERY SCORE — DANGEROUS HR (<40)")

r = compute_recovery_score(HRavg=35, HRV=60, SpO2=98, BR=15)
check("HR=35 (dangerous <40) → penalty applied, < 30", r < 30.0, str(r))

r = compute_recovery_score(HRavg=31, HRV=60, SpO2=98, BR=15)
check("HR=31 (very dangerous) → heavy penalty", r < 25.0, str(r))

r_35 = compute_recovery_score(HRavg=35, HRV=60, SpO2=98, BR=15)
r_38 = compute_recovery_score(HRavg=38, HRV=60, SpO2=98, BR=15)
check("HR=35 scores lower than HR=38", r_35 < r_38, f"{r_35} < {r_38}")

# result always in range
for hr, hrv, spo2, br in [
    (55,60,98,15), (40,40,96,12), (65,80,100,18),
    (80,30,94,22), (35,15,88,8), (29,9,69,3),
]:
    r = compute_recovery_score(HRavg=hr, HRV=hrv, SpO2=spo2, BR=br)
    check(f"Always in 0–30: HR={hr} HRV={hrv} SpO2={spo2} BR={br}",
          0 <= r <= 30.0, str(r))

# rounding
r = compute_recovery_score(HRavg=55, HRV=60, SpO2=98, BR=15)
check("Result rounded to 2dp", r == round(r, 2), str(r))


# ─────────────────────────────────────────────
# 4. FULL SLEEP SCORE
# ─────────────────────────────────────────────

section("4. FULL SLEEP SCORE — NORMAL")

r = compute_sleep_score(T=480, D=84, R=100, L=296, W=0, TB=480,
                        HRavg=55, HRV=60, SpO2=98, BR=15)
check("Excellent night → >= 75", r["SleepScore"] >= 75.0, str(r["SleepScore"]))
check("Grade: Good or Excellent", r["Grade"] in ("Good","Excellent"), r["Grade"])
check("Component sum = total", abs(r["DurationScore"]+r["QualityScore"]+r["RecoveryScore"] - r["SleepScore"]) < 0.1, str(r))

r = compute_sleep_score(T=240, D=42, R=50, L=148, W=0, TB=240,
                        HRavg=55, HRV=60, SpO2=98, BR=15)
check("4h sleep → DurationScore=20.0", r["DurationScore"] == 20.0, str(r["DurationScore"]))
check("4h sleep → not Excellent", r["Grade"] != "Excellent", r["Grade"])

r = compute_sleep_score(T=480, D=84, R=100, L=296, W=0, TB=480,
                        HRavg=110, HRV=15, SpO2=85, BR=25)
check("Poor recovery → RecoveryScore < 15", r["RecoveryScore"] < 15.0, str(r["RecoveryScore"]))

# more sleep = higher duration score
r_short = compute_sleep_score(T=300, D=52, R=65, L=183, W=0, TB=300,
                               HRavg=55, HRV=60, SpO2=98, BR=15)
r_long  = compute_sleep_score(T=480, D=84, R=100, L=296, W=0, TB=480,
                               HRavg=55, HRV=60, SpO2=98, BR=15)
check("More sleep → higher DurationScore",
      r_long["DurationScore"] > r_short["DurationScore"],
      f"{r_long['DurationScore']} > {r_short['DurationScore']}")

section("4. FULL SLEEP SCORE — GRADE THRESHOLDS")

# construct scores that hit each grade band
r = compute_sleep_score(T=480, D=86, R=110, L=284, W=0, TB=480,
                        HRavg=52, HRV=65, SpO2=99, BR=14)
check("Grade Excellent if >= 90", r["Grade"] == "Excellent" if r["SleepScore"] >= 90 else r["Grade"] in ("Good","Excellent","Average","Poor"), r["Grade"])

r = compute_sleep_score(T=350, D=60, R=80, L=210, W=10, TB=380,
                        HRavg=68, HRV=35, SpO2=96, BR=19)
check("Mediocre → Average or Poor", r["Grade"] in ("Average","Poor"), r["Grade"])

r = compute_sleep_score(T=150, D=20, R=30, L=100, W=30, TB=240,
                        HRavg=85, HRV=20, SpO2=93, BR=23)
check("Poor inputs → Poor grade", r["Grade"] == "Poor", r["Grade"])

section("4. FULL SLEEP SCORE — EDGE")

r = compute_sleep_score(T=0, D=0, R=0, L=0, W=0, TB=0,
                        HRavg=55, HRV=60, SpO2=98, BR=15)
check("T=0 → SleepScore=0", r["SleepScore"] == 0, str(r))
check("T=0 → note in result", "note" in r, str(r))

r = compute_sleep_score(T=9999, D=1800, R=2200, L=5999, W=0, TB=9999,
                        HRavg=52, HRV=70, SpO2=99, BR=14)
check("Extreme T → capped at 100", r["SleepScore"] <= 100.0, str(r["SleepScore"]))

r = compute_sleep_score(T=30, D=0, R=0, L=30, W=0, TB=480,
                        HRavg=200, HRV=200, SpO2=50, BR=50)
check("Worst inputs → score >= 0", r["SleepScore"] >= 0.0, str(r["SleepScore"]))

# all component scores in range
r = compute_sleep_score(T=480, D=84, R=100, L=296, W=0, TB=480,
                        HRavg=55, HRV=60, SpO2=98, BR=15)
check("DurationScore in 0–40", 0 <= r["DurationScore"] <= 40, str(r["DurationScore"]))
check("QualityScore in 0–30",  0 <= r["QualityScore"]  <= 30, str(r["QualityScore"]))
check("RecoveryScore in 0–30", 0 <= r["RecoveryScore"] <= 30, str(r["RecoveryScore"]))
check("SleepScore in 0–100",   0 <= r["SleepScore"]    <= 100, str(r["SleepScore"]))

# rounding
check("SleepScore rounded to 2dp", r["SleepScore"] == round(r["SleepScore"], 2), str(r["SleepScore"]))


# ─────────────────────────────────────────────
# 5. PREPROCESS SESSIONS
# ─────────────────────────────────────────────

section("5. PREPROCESS SESSIONS — NORMAL")

sessions_two = [
    {"startTimeMs": 1772904521000, "endTimeMs": 1772907916000,
     "totalMin": 56, "deepMin": 5, "lightMin": 41, "remMin": 9, "wakeMin": 0},
    {"startTimeMs": 1772909743000, "endTimeMs": 1772921650000,
     "totalMin": 198, "deepMin": 53, "lightMin": 118, "remMin": 26, "wakeMin": 0},
]
physio_two = [
    {"timestampMs": 1772906000000, "metric": "heart_rate",    "value": 62},
    {"timestampMs": 1772906000000, "metric": "hrv",           "value": 45},
    {"timestampMs": 1772906000000, "metric": "blood_oxygen",  "value": 97},
    {"timestampMs": 1772906000000, "metric": "breathing_rate","value": 14},
    {"timestampMs": 1772915000000, "metric": "heart_rate",    "value": 58},
    {"timestampMs": 1772915000000, "metric": "hrv",           "value": 50},
    {"timestampMs": 1772915000000, "metric": "blood_oxygen",  "value": 98},
    {"timestampMs": 1772915000000, "metric": "breathing_rate","value": 15},
]

p = preprocess_sessions(sessions_two, physio_two)
check("T = sum of sessions",   p["T"] == 254,  str(p["T"]))
check("D = sum of deep",       p["D"] == 58,   str(p["D"]))
check("R = sum of rem",        p["R"] == 35,   str(p["R"]))
check("L = sum of light",      p["L"] == 159,  str(p["L"]))
check("Gap added to W",        p["W"] > 0,     str(p["W"]))
check("TB spans full night",   p["TB"] > 254,  str(p["TB"]))
check("HRavg from in-session", p["HRavg"] == 60.0, str(p["HRavg"]))
check("HRV from in-session",   p["HRV"] == 47.5,   str(p["HRV"]))
check("SpO2 from in-session",  p["SpO2"] == 97.5,  str(p["SpO2"]))
check("BR from in-session",    p["BR"] == 14.5,    str(p["BR"]))

# gap reading excluded
physio_with_gap = physio_two + [
    {"timestampMs": 1772908500000, "metric": "heart_rate", "value": 999},
]
p2 = preprocess_sessions(sessions_two, physio_with_gap)
check("Gap reading excluded from HRavg", p2["HRavg"] == 60.0, str(p2["HRavg"]))

# unsorted sessions auto-sorted
sessions_unsorted = [sessions_two[1], sessions_two[0]]
p3 = preprocess_sessions(sessions_unsorted, physio_two)
check("Unsorted sessions → sorted, T=254", p3["T"] == 254, str(p3["T"]))
check("Unsorted sessions → gap still computed", p3["W"] > 0, str(p3["W"]))

section("5. PREPROCESS SESSIONS — EDGE")

p = preprocess_sessions([], [])
check("Empty sessions → T=0",  p["T"] == 0, str(p))
check("Empty sessions → no crash", True)

sessions_single = [
    {"startTimeMs": 1772904521000, "endTimeMs": 1772921650000,
     "totalMin": 254, "deepMin": 58, "lightMin": 159, "remMin": 35, "wakeMin": 2},
]
p = preprocess_sessions(sessions_single, physio_two)
check("Single session → T=254", p["T"] == 254, str(p["T"]))
check("Single session → no gap added to W (only wakeMin)", p["W"] == 2.0, str(p["W"]))
check("Single session → TB > 0", p["TB"] > 0, str(p["TB"]))

p = preprocess_sessions(sessions_two, [])
check("No physio → HRavg=0.0", p["HRavg"] == 0.0, str(p["HRavg"]))
check("No physio → HRV=0.0",   p["HRV"]   == 0.0, str(p["HRV"]))
check("No physio → SpO2=0.0",  p["SpO2"]  == 0.0, str(p["SpO2"]))
check("No physio → BR=0.0",    p["BR"]    == 0.0, str(p["BR"]))

# overlapping sessions — gap must not be negative
sessions_overlap = [
    {"startTimeMs": 1000, "endTimeMs": 5000,
     "totalMin": 60, "deepMin": 10, "lightMin": 40, "remMin": 10, "wakeMin": 0},
    {"startTimeMs": 4000, "endTimeMs": 8000,
     "totalMin": 60, "deepMin": 10, "lightMin": 40, "remMin": 10, "wakeMin": 0},
]
p = preprocess_sessions(sessions_overlap, [])
check("Overlapping sessions → W >= 0", p["W"] >= 0, str(p["W"]))

# three sessions
sessions_three = [
    {"startTimeMs": 1000000, "endTimeMs": 2000000,
     "totalMin": 15, "deepMin": 2, "lightMin": 10, "remMin": 3, "wakeMin": 0},
    {"startTimeMs": 2500000, "endTimeMs": 4000000,
     "totalMin": 20, "deepMin": 4, "lightMin": 12, "remMin": 4, "wakeMin": 0},
    {"startTimeMs": 4800000, "endTimeMs": 6500000,
     "totalMin": 25, "deepMin": 5, "lightMin": 15, "remMin": 5, "wakeMin": 0},
]
p = preprocess_sessions(sessions_three, [])
check("Three sessions → T=60", p["T"] == 60, str(p["T"]))
check("Three sessions → two gaps added to W", p["W"] > 0, str(p["W"]))

# only gap readings — all excluded
physio_gap_only = [
    {"timestampMs": 1772908500000, "metric": "heart_rate",    "value": 999},
    {"timestampMs": 1772908500000, "metric": "hrv",           "value": 999},
    {"timestampMs": 1772908500000, "metric": "blood_oxygen",  "value": 999},
    {"timestampMs": 1772908500000, "metric": "breathing_rate","value": 999},
]
p = preprocess_sessions(sessions_two, physio_gap_only)
check("All physio in gap → excluded, HRavg=0.0", p["HRavg"] == 0.0, str(p["HRavg"]))

# preprocess feeds directly into compute_sleep_score without crash
p = preprocess_sessions(sessions_two, physio_two)
r = compute_sleep_score(**p)
check("preprocess → compute_sleep_score → no crash", True)
check("preprocess → SleepScore in 0–100", 0 <= r["SleepScore"] <= 100, str(r["SleepScore"]))


# ─────────────────────────────────────────────
# 6. MONOTONICITY & CONSISTENCY
# ─────────────────────────────────────────────

section("6. MONOTONICITY & CONSISTENCY")

# more sleep = higher or equal duration score
scores = [compute_duration_score(t) for t in [60, 120, 240, 360, 480]]
check("Duration monotonically increases with T",
      all(scores[i] <= scores[i+1] for i in range(len(scores)-1)),
      str(scores))

# more wake = lower quality score
scores = [compute_quality_score(T=480, D=84, R=100, L=296-w, W=w, TB=480)
          for w in [0, 20, 50, 100, 200]]
check("Quality decreases as wake increases",
      all(scores[i] >= scores[i+1] for i in range(len(scores)-1)),
      str(scores))

# better HR = better recovery (within ideal range)
r_ideal = compute_recovery_score(HRavg=52, HRV=60, SpO2=98, BR=15)
r_above = compute_recovery_score(HRavg=80, HRV=60, SpO2=98, BR=15)
check("HR in ideal > HR above ideal", r_ideal > r_above,
      f"{r_ideal} > {r_above}")

# higher SpO2 = better recovery
r_96 = compute_recovery_score(HRavg=55, HRV=60, SpO2=96, BR=15)
r_93 = compute_recovery_score(HRavg=55, HRV=60, SpO2=93, BR=15)
r_88 = compute_recovery_score(HRavg=55, HRV=60, SpO2=88, BR=15)
check("SpO2 monotonically: 96 > 93 > 88", r_96 > r_93 > r_88,
      f"{r_96} > {r_93} > {r_88}")

# sleep score never exceeds sum of max components
r = compute_sleep_score(T=480, D=84, R=100, L=296, W=0, TB=480,
                        HRavg=52, HRV=65, SpO2=99, BR=14)
check("SleepScore <= 40+30+30=100", r["SleepScore"] <= 100.0, str(r["SleepScore"]))

# same inputs = same output (deterministic)
r1 = compute_sleep_score(T=480, D=84, R=100, L=296, W=0, TB=480,
                         HRavg=55, HRV=60, SpO2=98, BR=15)
r2 = compute_sleep_score(T=480, D=84, R=100, L=296, W=0, TB=480,
                         HRavg=55, HRV=60, SpO2=98, BR=15)
check("Deterministic: same inputs → same output",
      r1["SleepScore"] == r2["SleepScore"], str(r1["SleepScore"]))


# ─────────────────────────────────────────────
# 7. REAL DATA — YCBT RING
# ─────────────────────────────────────────────

section("7. REAL DATA — YCBT RING SAMPLE")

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

check("Real data → no crash",              True)
check("Real data → SleepScore 0–100",      0 <= r["SleepScore"]    <= 100, str(r["SleepScore"]))
check("Real data → DurationScore 0–40",    0 <= r["DurationScore"] <= 40,  str(r["DurationScore"]))
check("Real data → QualityScore 0–30",     0 <= r["QualityScore"]  <= 30,  str(r["QualityScore"]))
check("Real data → RecoveryScore 0–30",    0 <= r["RecoveryScore"] <= 30,  str(r["RecoveryScore"]))
check("Real data → Grade set",             r["Grade"] in ("Excellent","Good","Average","Poor"), r["Grade"])
check("Real data → T=254 preprocessed",    p["T"] == 254, str(p["T"]))
check("Real data → gap in W",              p["W"] > 0,    str(p["W"]))
check("Real data → HRavg in valid range",  30 < p["HRavg"] < 150, str(p["HRavg"]))
check("Real data → HRV in valid range",    10 < p["HRV"]   < 160, str(p["HRV"]))
check("Real data → SpO2 in valid range",   70 < p["SpO2"]  <= 100, str(p["SpO2"]))
check("Real data → BR in valid range",     4  < p["BR"]    < 30,   str(p["BR"]))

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