"""Read-only access to Firestore health data.

All collection paths and field names mirror the Android app's
``FirestoreHealthRepository``; see that class for the canonical schema.
"""

from datetime import datetime, timedelta, timezone

from google.cloud.firestore_v1 import FieldFilter

from app.firebase import get_firestore_client

_HEALTH_RECORDS = "healthRecords"
_SYNC_SESSIONS = "syncSessions"
_REPORTS = "reports"


def _user_ref(uid: str):
    return get_firestore_client().collection("users").document(uid)


# ── Sleep records ────────────────────────────────────────────────


async def get_sleep_records(uid: str, date: str | None = None) -> list[dict]:
    """Fetch SLEEP health records for *uid*.

    *date* is an ISO-8601 date string (``YYYY-MM-DD``).  When provided, only
    records whose ``startTime`` falls on that calendar day (UTC) are returned.
    When ``None``, records from the most recent 24-hour window are returned
    (matching the Android app's ``getRecentSleepRecords``).
    """
    ref = (
        _user_ref(uid)
        .collection(_HEALTH_RECORDS)
        .where(filter=FieldFilter("metricType", "==", "SLEEP"))
        .order_by("collectionTime", direction="DESCENDING")
    )
    docs = ref.stream()
    records = [d.to_dict() for d in docs]
    if not records:
        return []

    # Deduplicate by startTime (keep newest upload of each session)
    seen: set[str] = set()
    deduped: list[dict] = []
    for r in records:
        st = r.get("startTime", "")
        if st and st not in seen:
            seen.add(st)
            deduped.append(r)
    if not deduped:
        return []

    if date:
        return [r for r in deduped if r.get("startTime", "").startswith(date)]

    # Default: 24-hour window anchored on the latest record's startTime
    latest = deduped[0].get("startTime", "")
    try:
        latest_dt = datetime.fromisoformat(latest)
    except (ValueError, TypeError):
        return deduped[:1]

    cutoff = latest_dt - timedelta(hours=24)
    return [
        r for r in deduped
        if _parse_iso(r.get("startTime", ""), cutoff) >= cutoff
    ]


# ── Biometric records ───────────────────────────────────────────


_BIOMETRIC_TYPES = {"HEART_RATE", "BLOOD_OXYGEN", "HRV", "BREATHING_RATE"}


async def get_biometric_records(
    uid: str, start: datetime, end: datetime
) -> list[dict]:
    """Fetch biometric (HR, SpO2, HRV, BR) records within a time range."""
    ref = (
        _user_ref(uid)
        .collection(_HEALTH_RECORDS)
        .where(filter=FieldFilter("metricType", "in", list(_BIOMETRIC_TYPES)))
        .order_by("collectionTime", direction="DESCENDING")
    )
    docs = ref.stream()
    results: list[dict] = []
    for d in docs:
        r = d.to_dict()
        ct = _parse_iso(r.get("collectionTime", ""), start)
        if start <= ct <= end:
            results.append(r)
    return results


# ── Sleep history (for personalisation) ─────────────────────────


async def get_sleep_history(uid: str, days: int = 30) -> list[dict]:
    """Return up to *days* worth of SLEEP records for baseline calculation."""
    cutoff = datetime.now(timezone.utc) - timedelta(days=days)
    ref = (
        _user_ref(uid)
        .collection(_HEALTH_RECORDS)
        .where(filter=FieldFilter("metricType", "==", "SLEEP"))
        .order_by("collectionTime", direction="DESCENDING")
    )
    docs = ref.stream()
    results: list[dict] = []
    for d in docs:
        r = d.to_dict()
        ct = _parse_iso(r.get("collectionTime", ""), cutoff)
        if ct >= cutoff:
            results.append(r)
    return results


# ── User profile ────────────────────────────────────────────────


async def get_user_profile(uid: str) -> dict | None:
    doc = _user_ref(uid).get()
    return doc.to_dict() if doc.exists else None


# ── Sync sessions (for data-integrity validation) ───────────────


async def get_sync_session(uid: str, session_id: str) -> dict | None:
    doc = _user_ref(uid).collection(_SYNC_SESSIONS).document(session_id).get()
    return doc.to_dict() if doc.exists else None


# ── Reports ─────────────────────────────────────────────────────


async def write_report(uid: str, report_data: dict) -> str:
    """Write a report document and return its auto-generated ID."""
    from google.cloud.firestore_v1 import SERVER_TIMESTAMP

    report_data["generatedAt"] = SERVER_TIMESTAMP
    _, doc_ref = _user_ref(uid).collection(_REPORTS).add(report_data)
    return doc_ref.id


async def list_reports(uid: str, limit: int = 20) -> list[dict]:
    ref = (
        _user_ref(uid)
        .collection(_REPORTS)
        .order_by("generatedAt", direction="DESCENDING")
        .limit(limit)
    )
    results: list[dict] = []
    for d in ref.stream():
        data = d.to_dict()
        data["reportId"] = d.id
        results.append(data)
    return results


async def get_report(uid: str, report_id: str) -> dict | None:
    doc = _user_ref(uid).collection(_REPORTS).document(report_id).get()
    if not doc.exists:
        return None
    data = doc.to_dict()
    data["reportId"] = doc.id
    return data


# ── All active users (for cron) ─────────────────────────────────


async def list_all_user_uids() -> list[str]:
    """Return UIDs of all users who have at least one health record."""
    db = get_firestore_client()
    uids: list[str] = []
    for doc in db.collection("users").stream():
        uids.append(doc.id)
    return uids


# ── Helpers ──────────────────────────────────────────────────────


def _parse_iso(value: str, fallback: datetime) -> datetime:
    try:
        return datetime.fromisoformat(value)
    except (ValueError, TypeError):
        return fallback
