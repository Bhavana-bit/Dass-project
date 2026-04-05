"""Sleep score computation — STUB.

This module will eventually host the full algorithm (adapted from
``sleepscore_backend/pranathi_v1/sleepscorealgo.py`` and the personalised
variant in ``parth_v1/SleepScoreCalculator.kt``).

For now it returns hardcoded values so the API framework can be tested
end-to-end without coupling to the real algorithm.
"""


def compute_sleep_score(
    sleep_records: list[dict],
    biometrics: list[dict],
    history: list[dict],
    profile: dict | None,
) -> tuple[int, str]:
    """Compute a sleep score and grade label.

    Parameters
    ----------
    sleep_records:
        SLEEP health records for the target date.
    biometrics:
        HR / HRV / SpO2 / BR readings overlapping the sleep window.
    history:
        Past ~30 days of SLEEP records for personalisation baselines.
    profile:
        User profile (age, gender, etc.) — may influence ideal ranges.

    Returns
    -------
    (score, grade) where score ∈ [0, 100] and grade is one of
    "Excellent", "Good", "Average", or "Poor".
    """
    # TODO: plug in the real algorithm
    return 75, "Good"
