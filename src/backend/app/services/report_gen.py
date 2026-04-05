"""Report generation — STUB.

A report summarises the user's sleep data over a lookback window (typically
14 days).  The structured JSON is stored in Firestore under
``users/{uid}/reports/{reportId}`` and can be rendered to PDF on demand later.

Sections:
  1. Sleep summary — average duration, efficiency, score trend.
  2. Trends — nightly score graph data, stage-proportion changes.
  3. Disorder screening — aggregated screening results.
  4. Recommendations — personalised tips.

For now, hardcoded placeholder content is returned.
"""

from datetime import datetime, timezone


def generate_report(
    sleep_records: list[dict],
    biometrics: list[dict],
    profile: dict | None,
    lookback_days: int = 14,
    report_type: str = "on_demand",
) -> dict:
    """Build a report document ready for Firestore.

    Returns a dict with ``reportType``, ``summary``, and ``sections``.
    """
    # TODO: compute real summary statistics, trend data, and screening results
    return {
        "reportType": report_type,
        "lookbackDays": lookback_days,
        "summary": (
            "Over the past {n} days your average sleep score was 75 (Good). "
            "No significant disorder indicators were detected."
        ).format(n=lookback_days),
        "sections": [
            {
                "title": "Sleep Summary",
                "body": (
                    "Average duration: 7 h 15 min. Average efficiency: 88%. "
                    "Average score: 75."
                ),
            },
            {
                "title": "Trends",
                "body": "Scores have remained stable with no significant variation.",
            },
            {
                "title": "Disorder Screening",
                "body": "No elevated risk detected for apnoea or insomnia.",
            },
            {
                "title": "Recommendations",
                "body": (
                    "Maintain a consistent sleep schedule. Aim for 7–9 hours "
                    "of sleep per night."
                ),
            },
        ],
        "generatedAtIso": datetime.now(timezone.utc).isoformat(),
    }
