"""
sleep_insights.py
=================
Anomaly-detection functions for sleep data.
Disorders tracked: Apnea (A) | Insomnia (I)

Thresholds updated per INSIGHTS_METRICS.md review.

Each function returns None when not triggered, or a dict with:
  triggered  : True
  severity   : "urgent" | "attention" | "well"
  disorder   : "apnea" | "insomnia"
  title      : short label
  message    : plain-English description with the measured value
  questions  : list[str] – 4 hardcoded clinical follow-up questions
"""

from __future__ import annotations
import statistics
from typing import Optional

# Thresholds

SPO2_CRITICAL = 90.0    # < 90 %  → urgent hypoxemia (apnea threshold)
SPO2_MILD     = 94.0    # 90–94 % → mild desaturation (attention tier)
SPO2_NORMAL   = 95.0    # ≥ 95 %  → healthy

# Breathing rate (bpm)
BR_IDEAL_LOW  = 12.0
BR_IDEAL_HIGH = 20.0    # 20
BR_ELEVATED   = 20.0    # > 20  → attention
BR_CRITICAL   = 22.0    # 22 
# Wake counts per night
WAKE_SEVERE   = 6       # 6  
WAKE_MODERATE = 4       # 4–5 → attention 
# Sleep efficiency  (3–5 night avg, stored as fraction 0.0–1.0)
EFFICIENCY_IDEAL    = 0.85  # ≥ 85 % → healthy
EFFICIENCY_LOW      = 0.75  # 65–75 % → attention
EFFICIENCY_CRITICAL = 0.65  # < 65 %  → urgent

# Sleep duration in minutes (5–7 day avg)
DURATION_CRITICAL = 240     # < 4 h  → urgent
DURATION_SHORT    = 360     # < 6 h  → chronic risk
DURATION_ADEQUATE = 420     # UPDATED: was 360 → 420 (≥ 7 h)

# Deep sleep fraction (3–5 night avg)
DEEP_IDEAL_LOW  = 0.15      # 15–20 % ideal
DEEP_IDEAL_HIGH = 0.20
DEEP_SUPPRESSED = 0.13      # UPDATED: was 0.10 → 0.13

# Heart rate (bpm) during sleep
HR_IDEAL_HIGH = 70.0
HR_IDEAL_LOW  = 40.0
HR_ELEVATED   = 75.0    # > 75 → attention
HR_CRITICAL   = 90.0    # UPDATED: was 85 → 90

# Rolling history constants
HISTORY_MIN_NIGHTS = 5
ROLLING_AVG_SHORT  = 360    # < 6 h rolling avg → attention

# Helper utilities

def safe_efficiency(data: dict) -> Optional[float]:
    """Return sleep efficiency as a fraction (0–1), or None if data missing/invalid."""
    t = data.get("T", 0)
    if t <= 0:
        return None
    tib = data.get("TIB", 0) or data.get("timeInBed", 0)
    if tib <= 0:
        return None
    return min(max(t / tib, 0.0), 1.0)


def rolling_avg_total(history: list[dict], n: int = HISTORY_MIN_NIGHTS) -> Optional[float]:
    """Rolling average of total sleep (minutes) over the last n nights."""
    if not history or len(history) < n:
        return None
    values = [r.get("T", 0) for r in history[-n:] if r.get("T", 0) > 0]
    if len(values) < n:
        return None
    return sum(values) / len(values)


def bedtime_std_minutes(history: list[dict], n: int = 7) -> Optional[float]:
    """Std-dev of bedtime (minutes past midnight) over last n nights."""
    if not history or len(history) < n:
        return None
    bedtimes = [r.get("bedtimeMinutes") for r in history[-n:] if r.get("bedtimeMinutes") is not None]
    if len(bedtimes) < n:
        return None
    return statistics.stdev(bedtimes)


def wake_time_std_minutes(history: list[dict], n: int = 7) -> Optional[float]:
    """Std-dev of wake time (minutes past midnight) over last n nights."""
    if not history or len(history) < n:
        return None
    wake_times = [r.get("wakeTimeMinutes") for r in history[-n:] if r.get("wakeTimeMinutes") is not None]
    if len(wake_times) < n:
        return None
    return statistics.stdev(wake_times)


# URGENT 

def detect_urgent_spo2_critical(data: dict) -> Optional[dict]:
    """
    Urgent – Apnea
    SpO2 < 90 % during sleep → possible airway obstruction.
    """
    spo2 = data.get("SpO2", 0)
    if spo2 <= 0 or spo2 >= SPO2_CRITICAL:
        return None
    return {
        "triggered": True,
        "severity": "urgent",
        "disorder": "apnea",
        "title": "Critical blood oxygen drop",
        "message": (
            f"Your blood oxygen dropped to {spo2:.0f}% during sleep, "
            "below the 90% safety threshold, indicating possible airway obstruction."
        ),
        "questions": [ 
            "Did you feel short of breath, gasp, or wake up choking at any point last night?",
            "Has anyone told you that you snore loudly or stop breathing during sleep?",
            "Do you experience morning headaches or feel unrefreshed even after a full night of sleep?",
            "Do you sleep on your back, and have you noticed symptoms worsening in that position?",
        ],
    }


def detect_urgent_severe_fragmentation(data: dict, sleep_record: dict) -> Optional[dict]:
    """
    Urgent – Apnea
    Wake count ≥ 6 per night.
    UPDATED: was > 8, now ≥ 6 (per INSIGHTS_METRICS.md #2)
    """
    wake_count = sleep_record.get("wakeCount", sleep_record.get("wake_count", 0))
    if wake_count <= 0 or wake_count < WAKE_SEVERE:
        return None
    return {
        "triggered": True,
        "severity": "urgent",
        "disorder": "apnea",
        "title": "Severe sleep fragmentation",
        "message": (
            f"You woke up {wake_count} times during the night, significantly higher "
            "than normal and may indicate repeated sleep disturbances."
        ),
        "questions": [
            "Do you remember waking up, or do you only know from the data — suggesting micro-arousals?",
            "Were you aware of any external disturbances (noise, light, temperature) causing the wake-ups?",
            "Do you feel excessively sleepy during the day or struggle to stay awake after lunch?",
            "Are you taking any medications, caffeine, or alcohol close to bedtime that might be disrupting sleep?",
        ],
    }


def detect_urgent_breathing_rate_critical(data: dict) -> Optional[dict]:
    """
    Urgent – Apnea
    Breathing rate > 22 bpm during sleep.
    UPDATED: was > 24, now > 22 (per INSIGHTS_METRICS.md #3)
    """
    br = data.get("BR", 0)
    if br <= 0 or br <= BR_CRITICAL:
        return None
    return {
        "triggered": True,
        "severity": "urgent",
        "disorder": "apnea",
        "title": "Critically elevated breathing rate",
        "message": (
            f"Your breathing rate was {br:.0f} breaths per minute during sleep, "
            "significantly above the normal range and may indicate irregular breathing patterns."
        ),
        "questions": [
            "Do you have any history of asthma, COPD, or respiratory illness affecting nighttime breathing?",
            "Did you experience nasal congestion, allergies, or a cold recently that might obstruct airflow?",
            "Were you feeling anxious or stressed before bed last night?",
            "Have you noticed this pattern recurring, or was last night unusual in some way?",
        ],
    }


def detect_urgent_efficiency_critical(data: dict) -> Optional[dict]:
    """
    Urgent – Insomnia
    Sleep efficiency < 65 %.
    """
    eff = safe_efficiency(data)
    if eff is None or eff >= EFFICIENCY_CRITICAL:
        return None
    return {
        "triggered": True,
        "severity": "urgent",
        "disorder": "insomnia",
        "title": "Critically low sleep efficiency",
        "message": (
            f"Your sleep efficiency was {eff * 100:.0f}%, meaning a significant portion "
            "of your time in bed was spent awake, indicating difficulty maintaining sleep."
        ),
        "questions": [
            "How long did it take you to fall asleep after getting into bed last night?",
            "Did you lie in bed awake for extended periods — at the start of the night or after waking mid-night?",
            "Are you using your bed for activities other than sleep, such as watching TV or scrolling your phone?",
            "Have you been experiencing racing thoughts, worry, or anxiety when trying to fall asleep?",
        ],
    }


def detect_urgent_hr_critical(data: dict) -> Optional[dict]:
    """
    Urgent – Apnea
    Average nocturnal HR > 90 bpm.
    UPDATED: was > 85, now > 90 (per INSIGHTS_METRICS.md #4)
    """
    hr = data.get("HRavg", 0)
    if hr <= 0 or hr <= HR_CRITICAL:
        return None
    return {
        "triggered": True,
        "severity": "urgent",
        "disorder": "apnea",
        "title": "Critically elevated heart rate during sleep",
        "message": (
            f"Your average heart rate during sleep was {hr:.0f} bpm, unusually high "
            "and may indicate significant physiological stress or disrupted sleep."
        ),
        "questions": [
            "Did you exercise intensely, consume stimulants, or experience high stress late in the day?",
            "Do you have any known cardiac conditions or have you recently been ill with a fever?",
            "Have you noticed your heart racing or feeling palpitations when you wake up at night?",
            "Is this an isolated night, or has your resting heart rate been elevated for several nights in a row?",
        ],
    }


# NEEDS ATTENTION  (5 functions)

def detect_attention_spo2_mild(data: dict) -> Optional[dict]:
    """
    Attention – Apnea
    SpO2 between 90–94 % (mild desaturation).
    """
    spo2 = data.get("SpO2", 0)
    if spo2 <= 0 or not (SPO2_CRITICAL <= spo2 < SPO2_MILD):
        return None
    return {
        "triggered": True,
        "severity": "attention",
        "disorder": "apnea",
        "title": "Mild blood oxygen reduction",
        "message": (
            f"Your blood oxygen averaged {spo2:.0f}%, slightly below the ideal range "
            "and may indicate mild breathing irregularities during sleep."
        ),
        "questions": [
            "Do you snore regularly, and has anyone observed pauses in your breathing while you sleep?",
            "Do you sleep with adequate ventilation, or is your bedroom warm and poorly aired?",
            "Do you feel rested in the morning, or do you still feel fatigued after waking?",
            "Do you have any nasal or upper airway issues such as a deviated septum or enlarged tonsils?",
        ],
    }


def detect_attention_moderate_fragmentation(data: dict, sleep_record: dict) -> Optional[dict]:
    """
    Attention – Apnea
    Wake count 4–5 per night.
    UPDATED: upper bound was 7, now 5 (per INSIGHTS_METRICS.md #8)
    """
    wake_count = sleep_record.get("wakeCount", sleep_record.get("wake_count", 0))
    if wake_count <= 0 or not (WAKE_MODERATE <= wake_count < WAKE_SEVERE):
        return None
    return {
        "triggered": True,
        "severity": "attention",
        "disorder": "apnea",
        "title": "Moderate sleep fragmentation",
        "message": (
            f"You woke up {wake_count} times during the night, higher than normal "
            "and may indicate mild sleep disturbances."
        ),
        "questions": [
            "Do the wake-ups seem to follow a pattern — for example, always after the same amount of sleep?",
            "Do you have any pain, discomfort, or urge to use the bathroom that's causing you to wake up?",
            "Has your sleep environment changed recently (new mattress, partner, pet, noise source)?",
            "Do you feel that your sleep is lighter than usual, or that you are easily roused by small sounds?",
        ],
    }


def detect_attention_breathing_rate_elevated(data: dict) -> Optional[dict]:
    """
    Attention – Apnea
    Breathing rate 20–22 bpm during sleep.
    UPDATED: was 20–24, now 20–22 (per INSIGHTS_METRICS.md #10)
    """
    br = data.get("BR", 0)
    if br <= 0 or not (BR_ELEVATED < br <= BR_CRITICAL):
        return None
    return {
        "triggered": True,
        "severity": "attention",
        "disorder": "apnea",
        "title": "Elevated breathing rate",
        "message": (
            f"Your breathing rate was {br:.0f} breaths per minute during sleep, "
            "slightly above the normal range and may indicate mild breathing irregularities."
        ),
        "questions": [
            "Did you go to sleep with any respiratory symptoms such as a stuffy nose or cough?",
            "Were you in a warm or poorly ventilated room last night?",
            "Has your breathing rate been elevated for multiple nights, or is this a one-off?",
            "Do you have any history of sleep-related breathing disorders or anxiety that affects breathing?",
        ],
    }


def detect_attention_deep_sleep_suppressed(data: dict) -> Optional[dict]:
    """
    Attention – Insomnia
    Deep sleep < 13 % of total sleep time.
    UPDATED: was < 10 %, now < 13 % (per INSIGHTS_METRICS.md #11)
    """
    t = data.get("T", 0)
    d = data.get("D", 0)
    if t <= 0:
        return None
    deep_pct = d / t
    if deep_pct >= DEEP_SUPPRESSED:
        return None
    return {
        "triggered": True,
        "severity": "attention",
        "disorder": "insomnia",
        "title": "Low deep sleep",
        "message": (
            f"Your deep sleep was {deep_pct * 100:.0f}% of your total sleep, "
            "below the expected range and may lead to feeling unrefreshed."
        ),
        "questions": [
            "Did you consume alcohol before bed? Even moderate amounts significantly suppress deep sleep.",
            "Are you taking any medications — antidepressants, beta-blockers, or benzodiazepines — that can reduce slow-wave sleep?",
            "How physically active were you yesterday? Both very high and very low activity can affect deep sleep.",
            "Have you been under significant mental or emotional stress recently?",
        ],
    }


def detect_attention_chronic_short_sleep(data: dict, history: list[dict]) -> Optional[dict]:
    """
    Attention – Insomnia
    Rolling average total sleep < 6 h over past 5 nights.
    """
    rolling_avg = rolling_avg_total(history, n=HISTORY_MIN_NIGHTS)
    if rolling_avg is None or rolling_avg >= ROLLING_AVG_SHORT:
        return None
    avg_hrs = rolling_avg / 60
    return {
        "triggered": True,
        "severity": "attention",
        "disorder": "insomnia",
        "title": "Chronically short sleep duration",
        "message": (
            f"Your average sleep over the past 5 nights is {avg_hrs:.1f} hours, "
            "consistently below the recommended range."
        ),
        "questions": [
            "Is the short sleep driven by not being able to fall asleep, waking too early, or simply not enough time in bed?",
            "What is your work or social schedule like — are late nights or early mornings structurally forced on you?",
            "Do you notice any impact on your mood, concentration, or reaction time during the day?",
            "Have you tried going to bed earlier, and if so, were you able to fall asleep or did you lie awake?",
        ],
    }


def detect_attention_irregular_schedule(history: list[dict]) -> Optional[dict]:
    """
    Attention – Insomnia
    NEW: Bedtime or wake time SD > 60 min over 7 nights.
    Added per INSIGHTS_METRICS.md #17 recommendation.
    """
    bedtime_std = bedtime_std_minutes(history, n=7)
    wake_std    = wake_time_std_minutes(history, n=7)

    if bedtime_std is None and wake_std is None:
        return None

    bedtime_irregular = bedtime_std is not None and bedtime_std > 60
    wake_irregular    = wake_std    is not None and wake_std    > 60

    if not (bedtime_irregular or wake_irregular):
        return None

    parts = []
    if bedtime_irregular:
        parts.append(f"bedtime varied by ±{bedtime_std:.0f} min")
    if wake_irregular:
        parts.append(f"wake time varied by ±{wake_std:.0f} min")

    return {
        "triggered": True,
        "severity": "attention",
        "disorder": "insomnia",
        "title": "Irregular sleep schedule",
        "message": (
            f"Your {' and '.join(parts)} over the past week, above the recommended "
            "60-minute variation and may be disrupting your body clock."
        ),
        "questions": [
            "What is causing the variability — shift work, social obligations, or difficulty falling asleep consistently?",
            "Do you notice that you feel worse on days after a later-than-usual bedtime?",
            "Have you tried setting a fixed wake alarm even on weekends to anchor your schedule?",
            "Is there a target bedtime window that would realistically work for your lifestyle?",
        ],
    }


# GOING WELL 

def detect_well_spo2_stable(data: dict, sleep_record: dict) -> Optional[dict]:
    """
    Going Well – Apnea
    SpO2 ≥ 95 % and wake count < 4.
    """
    spo2       = data.get("SpO2", 0)
    wake_count = sleep_record.get("wakeCount", sleep_record.get("wake_count", 0))
    if spo2 <= 0 or not (spo2 >= SPO2_NORMAL and wake_count < WAKE_MODERATE):
        return None
    return {
        "triggered": True,
        "severity": "well",
        "disorder": "apnea",
        "title": "Stable blood oxygen and sleep",
        "message": (
            f"Your blood oxygen remained stable at {spo2:.0f}% with only {wake_count} "
            "wake-up(s) — indicating healthy sleep breathing patterns."
        ),
        "questions": [
            "What did you do differently yesterday that may have supported such good oxygen levels?",
            "Are you sleeping on your side, which tends to keep airways open naturally?",
            "Did you avoid alcohol, heavy meals, or late-night screen time before bed?",
            "How did you feel when you woke up — rested, energised, or still a little groggy?",
        ],
    }


def detect_well_breathing_normal(data: dict) -> Optional[dict]:
    """
    Going Well – Apnea
    Breathing rate 12–20 bpm and SpO2 ≥ 95 %.
    UPDATED upper bound: was 18 bpm → 20 bpm (per INSIGHTS_METRICS.md #14)
    """
    br   = data.get("BR", 0)
    spo2 = data.get("SpO2", 0)
    if br <= 0 or spo2 <= 0:
        return None
    if not (BR_IDEAL_LOW <= br <= BR_IDEAL_HIGH and spo2 >= SPO2_NORMAL):
        return None
    return {
        "triggered": True,
        "severity": "well",
        "disorder": "apnea",
        "title": "Normal breathing during sleep",
        "message": (
            f"Your breathing rate was {br:.0f} breaths per minute — within the healthy range — "
            "and oxygen levels remained stable, indicating normal respiratory patterns."
        ),
        "questions": [
            "Have you been maintaining consistent sleep and wake times that might be supporting this regularity?",
            "Did any lifestyle factors today — exercise, diet, stress levels — feel especially balanced?",
            "Is this breathing pattern consistent with your recent nights, or is tonight an improvement?",
            "Are there any habits before bed that you'd like to keep tracking as possible contributors?",
        ],
    }


def detect_well_sleep_efficiency(data: dict) -> Optional[dict]:
    """
    Going Well – Insomnia
    Sleep efficiency ≥ 85 % with total sleep ≥ 7 h.
    UPDATED duration: was ≥ 6 h → ≥ 7 h (per INSIGHTS_METRICS.md #15)
    """
    eff = safe_efficiency(data)
    t   = data.get("T", 0)
    if eff is None or not (eff >= EFFICIENCY_IDEAL and t >= DURATION_ADEQUATE):
        return None
    hrs = t / 60
    return {
        "triggered": True,
        "severity": "well",
        "disorder": "insomnia",
        "title": "Healthy sleep efficiency",
        "message": (
            f"Your sleep efficiency was {eff * 100:.0f}% with {hrs:.1f} hours of sleep, "
            "indicating good sleep quality and duration."
        ),
        "questions": [
            "What time did you go to bed and wake up — was this consistent with your usual schedule?",
            "Did you feel any pre-sleep anxiety or restlessness, or did you fall asleep quickly?",
            "How do you feel this morning compared to nights with lower efficiency?",
            "Were there specific conditions last night (cool room, dark environment, no screens) worth noting?",
        ],
    }


def detect_well_deep_sleep_adequate(data: dict) -> Optional[dict]:
    """
    Going Well – Insomnia
    Deep sleep ≥ 15 % of total sleep and total sleep ≥ 5 h.
    """
    t = data.get("T", 0)
    d = data.get("D", 0)
    if t <= 0:
        return None
    deep_pct = d / t
    if not (deep_pct >= DEEP_IDEAL_LOW and t >= 300):
        return None
    return {
        "triggered": True,
        "severity": "well",
        "disorder": "insomnia",
        "title": "Healthy deep sleep",
        "message": (
            f"Your deep sleep was {deep_pct * 100:.0f}% of total sleep time, "
            "within the healthy range and supporting physical recovery."
        ),
        "questions": [
            "How do your muscles and joints feel this morning — any soreness or stiffness?",
            "Did you exercise yesterday, and do you think it contributed to deeper sleep?",
            "Were you in bed during your natural biological sleep window (roughly 10 PM – 7 AM)?",
            "Have you noticed certain days reliably produce better deep sleep — what's different on those days?",
        ],
    }


def detect_well_consistent_schedule(history: list[dict]) -> Optional[dict]:
    """
    Going Well – Insomnia
    Bedtime SD ≤ 30 min AND wake time SD ≤ 30 min over 7 nights.
    UPDATED: added wake-time SD condition (per INSIGHTS_METRICS.md #17)
    """
    bedtime_std = bedtime_std_minutes(history, n=7)
    wake_std    = wake_time_std_minutes(history, n=7)
    if bedtime_std is None or wake_std is None:
        return None
    if not (bedtime_std <= 30 and wake_std <= 30):
        return None
    return {
        "triggered": True,
        "severity": "well",
        "disorder": "insomnia",
        "title": "Consistent sleep schedule",
        "message": (
            f"Your bedtime varied by only ±{bedtime_std:.0f} min and wake time by "
            f"±{wake_std:.0f} min over the past week — a stable, well-aligned routine."
        ),
        "questions": [
            "What helps you maintain this schedule — an alarm, a natural body clock, or a routine?",
            "Do you keep a consistent schedule on weekends, or does social life shift your timing?",
            "Have you noticed more stable mood and energy on days following a consistent schedule?",
            "Are there upcoming travel or shift changes that might disrupt this pattern soon?",
        ],
    }


# Master runner

def run_all_insights(
    data: dict,
    sleep_record: dict,
    history: list[dict],
) -> list[dict]:
    """
    Run every detection function and return triggered insights sorted by severity.

    Parameters
    ----------
    data         : single-night metrics — keys: SpO2, BR, HRavg, T (min), D (min), TIB (min)
    sleep_record : single-night record  — keys: wakeCount / wake_count
    history      : list of past-night dicts (same shape as data), most recent last
                   each entry also needs: bedtimeMinutes, wakeTimeMinutes
    """
    candidates = [
        # ── Urgent ──────────────────────────────────────────────────────────
        detect_urgent_spo2_critical(data),
        detect_urgent_severe_fragmentation(data, sleep_record),
        detect_urgent_breathing_rate_critical(data),
        detect_urgent_efficiency_critical(data),
        detect_urgent_hr_critical(data),
        # ── Needs Attention ──────────────────────────────────────────────────
        detect_attention_spo2_mild(data),
        detect_attention_moderate_fragmentation(data, sleep_record),
        detect_attention_breathing_rate_elevated(data),
        detect_attention_deep_sleep_suppressed(data),
        detect_attention_chronic_short_sleep(data, history),
        detect_attention_irregular_schedule(history),
        # ── Going Well ───────────────────────────────────────────────────────
        detect_well_spo2_stable(data, sleep_record),
        detect_well_breathing_normal(data),
        detect_well_sleep_efficiency(data),
        detect_well_deep_sleep_adequate(data),
        detect_well_consistent_schedule(history),
    ]

    order = {"urgent": 0, "attention": 1, "well": 2}
    triggered = [r for r in candidates if r and r.get("triggered")]
    triggered.sort(key=lambda r: order.get(r["severity"], 99))
    return triggered

# Smoke-test  (python sleep_insights.py)

if __name__ == "__main__":
    sample_data = {
        "SpO2":  88.0,   # urgent SpO2
        "BR":    23.0,   # urgent BR  (> 22)
        "HRavg": 92.0,   # urgent HR  (> 90)
        "T":     200,    # 3 h 20 min → urgent duration
        "D":     15,     # 7.5 % deep → attention
        "TIB":   480,    # efficiency ≈ 42 % → urgent
    }
    sample_record  = {"wakeCount": 7}    # ≥ 6 → urgent fragmentation
    sample_history = [
        {"T": 300, "bedtimeMinutes": 1380, "wakeTimeMinutes": 420},
        {"T": 310, "bedtimeMinutes": 1410, "wakeTimeMinutes": 440},
        {"T": 290, "bedtimeMinutes": 1350, "wakeTimeMinutes": 410},
        {"T": 305, "bedtimeMinutes": 1390, "wakeTimeMinutes": 430},
        {"T": 295, "bedtimeMinutes": 1370, "wakeTimeMinutes": 420},
        {"T": 300, "bedtimeMinutes": 1380, "wakeTimeMinutes": 425},
        {"T": 310, "bedtimeMinutes": 1395, "wakeTimeMinutes": 435},
    ]

    results = run_all_insights(sample_data, sample_record, sample_history)
    print(f"\n{'='*60}\n  {len(results)} insight(s) triggered\n{'='*60}\n")
    for r in results:
        print(f"[{r['severity'].upper()}] [{r['disorder'].upper()}]  {r['title']}")
        print(f"  {r['message']}")
        for i, q in enumerate(r["questions"], 1):
            print(f"    {i}. {q}")
        print()