"""Sleep disorder screening — STUB.

Planned screens:
  • Obstructive sleep apnoea — SpO2 desaturation patterns, breathing-rate
    irregularity, frequent awakenings.
  • Insomnia — sleep-onset latency, sleep efficiency, total sleep time
    consistently below threshold.
  • Other pattern-driven disorders (e.g. restless legs, circadian rhythm
    disorders) may be added later.

For now, every screen returns a hardcoded "low-risk" result.
"""

from dataclasses import dataclass


@dataclass(frozen=True, slots=True)
class ScreeningResult:
    disorder: str
    risk_level: str
    recommendation: str


_STUB_RESULTS: dict[str, ScreeningResult] = {
    "apnea": ScreeningResult(
        disorder="obstructive_sleep_apnoea",
        risk_level="low",
        recommendation=(
            "No significant signs of sleep apnoea detected in the review "
            "period.  Continue monitoring."
        ),
    ),
    "insomnia": ScreeningResult(
        disorder="insomnia",
        risk_level="low",
        recommendation=(
            "Sleep patterns appear within normal bounds.  No action needed "
            "at this time."
        ),
    ),
}


def screen_for_disorders(
    sleep_records: list[dict],
    biometrics: list[dict],
    profile: dict | None,
    screening_type: str = "all",
) -> list[ScreeningResult]:
    """Run disorder screens and return a list of results.

    *screening_type* is ``"apnea"``, ``"insomnia"``, or ``"all"``.
    """
    # TODO: plug in real screening algorithms
    if screening_type == "all":
        return list(_STUB_RESULTS.values())
    result = _STUB_RESULTS.get(screening_type)
    return [result] if result else []
