"""Read-only access to Firestore health data.

All collection paths and field names mirror the Android app's
``FirestoreHealthRepository``; see that class for the canonical schema.
"""

import asyncio
from datetime import datetime, timedelta, timezone

from google.cloud.firestore_v1 import FieldFilter

from app.firebase import get_firestore_client

_HEALTH_RECORDS = "healthRecords"
_SYNC_SESSIONS = "syncSessions"
_REPORTS = "reports"
_SLEEP_SCORES = "sleepScores"

_ALGORITHM_VERSION = 1


def _user_ref(uid: str):
    return get_firestore_client().collection("users").document(uid)


# ── Sleep records ────────────────────────────────────────────────


def _fetch_sleep_records_sync(uid: str) -> list[dict]:
    ref = (
        _user_ref(uid)
        .collection(_HEALTH_RECORDS)
        .where(filter=FieldFilter("metricType", "==", "SLEEP"))
        .order_by("collectionTime", direction="DESCENDING")
    )
    return [d.to_dict() for d in ref.stream()]


async def get_sleep_records(uid: str, date: str | None = None) -> list[dict]:
    """Fetch SLEEP health records for *uid*.

    *date* is an ISO-8601 date string (``YYYY-MM-DD``).  When provided, only
    records whose ``startTime`` falls on that calendar day (UTC) are returned.
    When ``None``, records from the most recent 24-hour window are returned
    (matching the Android app's ``getRecentSleepRecords``).
    """
    records = await asyncio.to_thread(_fetch_sleep_records_sync, uid)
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
    return [r for r in deduped if _parse_iso(r.get("startTime", ""), cutoff) >= cutoff]


# ── Biometric records ───────────────────────────────────────────


_BIOMETRIC_TYPES = {"HEART_RATE", "BLOOD_OXYGEN", "HRV", "BREATHING_RATE"}


def _fetch_biometric_records_sync(uid: str) -> list[dict]:
    ref = (
        _user_ref(uid)
        .collection(_HEALTH_RECORDS)
        .where(filter=FieldFilter("metricType", "in", list(_BIOMETRIC_TYPES)))
        .order_by("collectionTime", direction="DESCENDING")
    )
    return [d.to_dict() for d in ref.stream()]


async def get_biometric_records(uid: str, start: datetime, end: datetime) -> list[dict]:
    """Fetch biometric (HR, SpO2, HRV, BR) records within a time range."""
    all_records = await asyncio.to_thread(_fetch_biometric_records_sync, uid)
    results: list[dict] = []
    for r in all_records:
        ct = _parse_iso(r.get("collectionTime", ""), start)
        if start <= ct <= end:
            results.append(r)
    return results


# ── Sleep history (for personalisation) ─────────────────────────


def _fetch_sleep_history_sync(uid: str) -> list[dict]:
    return _fetch_sleep_records_sync(uid)


async def get_sleep_history(uid: str, days: int = 30) -> list[dict]:
    """Return up to *days* worth of SLEEP records for baseline calculation."""
    cutoff = datetime.now(timezone.utc) - timedelta(days=days)
    all_records = await asyncio.to_thread(_fetch_sleep_history_sync, uid)
    results: list[dict] = []
    for r in all_records:
        ct = _parse_iso(r.get("collectionTime", ""), cutoff)
        if ct >= cutoff:
            results.append(r)
    return results


# ── User profile ────────────────────────────────────────────────


def _get_user_profile_sync(uid: str) -> dict | None:
    doc = _user_ref(uid).get()  # sync client; not awaitable
    return doc.to_dict() if doc.exists else None  # type: ignore[union-attr]


async def get_user_profile(uid: str) -> dict | None:
    return await asyncio.to_thread(_get_user_profile_sync, uid)


# ── Sync sessions (for data-integrity validation) ───────────────


def _get_sync_session_sync(uid: str, session_id: str) -> dict | None:
    doc = _user_ref(uid).collection(_SYNC_SESSIONS).document(session_id).get()
    return doc.to_dict() if doc.exists else None


async def get_sync_session(uid: str, session_id: str) -> dict | None:
    return await asyncio.to_thread(_get_sync_session_sync, uid, session_id)


# ── Reports ─────────────────────────────────────────────────────


def _write_report_sync(uid: str, report_data: dict) -> str:
    from google.cloud.firestore_v1 import SERVER_TIMESTAMP

    data = {**report_data, "generatedAt": SERVER_TIMESTAMP}
    _, doc_ref = _user_ref(uid).collection(_REPORTS).add(data)
    return doc_ref.id


async def write_report(uid: str, report_data: dict) -> str:
    """Write a report document and return its auto-generated ID."""
    return await asyncio.to_thread(_write_report_sync, uid, report_data)


def _list_reports_sync(uid: str, limit: int) -> list[dict]:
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


async def list_reports(uid: str, limit: int = 20) -> list[dict]:
    return await asyncio.to_thread(_list_reports_sync, uid, limit)


def _get_report_sync(uid: str, report_id: str) -> dict | None:
    doc = _user_ref(uid).collection(_REPORTS).document(report_id).get()
    if not doc.exists:
        return None
    data = doc.to_dict()
    data["reportId"] = doc.id
    return data


async def get_report(uid: str, report_id: str) -> dict | None:
    return await asyncio.to_thread(_get_report_sync, uid, report_id)


# ── All active users (for cron) ─────────────────────────────────


def _list_all_user_uids_sync() -> list[str]:
    db = get_firestore_client()
    return [doc.id for doc in db.collection("users").stream()]


async def list_all_user_uids() -> list[str]:
    """Return UIDs of all registered users."""
    return await asyncio.to_thread(_list_all_user_uids_sync)


# ── Helpers ──────────────────────────────────────────────────────


def _parse_iso(value: str, fallback: datetime) -> datetime:
    try:
        dt = datetime.fromisoformat(value)
        # Ensure timezone-aware so comparisons with aware datetimes don't raise
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        return dt
    except (ValueError, TypeError):
        return fallback


# ── Sleep score cache ────────────────────────────────────────────


def _get_cached_score_sync(uid: str, date_str: str) -> dict | None:
    doc = (
        _user_ref(uid)
        .collection(_SLEEP_SCORES)
        .document(date_str)
        .get()
    )
    if not doc.exists:
        return None
    data = doc.to_dict()
    if data.get("algorithmVersion") != _ALGORITHM_VERSION:
        return None
    return data


async def get_cached_score(uid: str, date_str: str) -> dict | None:
    """Return cached sleep score for *date_str* if it exists and matches the
    current algorithm version, otherwise ``None``."""
    return await asyncio.to_thread(_get_cached_score_sync, uid, date_str)


def _write_score_cache_sync(uid: str, date_str: str, score: int, grade: str) -> None:
    from google.cloud.firestore_v1 import SERVER_TIMESTAMP

    _user_ref(uid).collection(_SLEEP_SCORES).document(date_str).set({
        "score": score,
        "grade": grade,
        "computedAt": SERVER_TIMESTAMP,
        "algorithmVersion": _ALGORITHM_VERSION,
    })


async def write_score_cache(uid: str, date_str: str, score: int, grade: str) -> None:
    """Persist a computed sleep score for later retrieval."""
    await asyncio.to_thread(_write_score_cache_sync, uid, date_str, score, grade)
