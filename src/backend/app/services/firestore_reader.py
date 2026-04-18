"""Read-only access to Firestore health data.

Collection paths and field names mirror the Android app's schema v2
(see ``data/ingest/FirestoreSchema.kt``):

    users/{uid}/sleepSessions/{sid}                  -- one doc per night
    users/{uid}/sleepSessions/{sid}/biometrics/{bid} -- in-session vitals
    users/{uid}/biometrics/{bid}                     -- out-of-session vitals
    users/{uid}/activityRecords/{aid}                -- sport / ecg / composite
    users/{uid}/sleepScores/{YYYY-MM-DD}             -- cached scores
    users/{uid}/reports/{autoId}                     -- generated reports
"""

import asyncio
from datetime import datetime, timedelta, timezone

from google.cloud.firestore_v1 import FieldFilter

from app.firebase import get_firestore_client

_SLEEP_SESSIONS = "sleepSessions"
_BIOMETRICS = "biometrics"
_SYNC_SESSIONS = "syncSessions"
_REPORTS = "reports"
_SLEEP_SCORES = "sleepScores"

_ALGORITHM_VERSION = 2

_BIOMETRIC_TYPES = {
    "HEART_RATE",
    "BLOOD_OXYGEN",
    "HRV",
    "BREATHING_RATE",
    "TEMPERATURE",
    "BLOOD_PRESSURE",
    "BLOOD_SUGAR",
}


def _user_ref(uid: str):
    return get_firestore_client().collection("users").document(uid)


def _db():
    return get_firestore_client()


# ── Sleep sessions ──────────────────────────────────────────────


def _fetch_sleep_sessions_sync(uid: str) -> list[dict]:
    ref = (
        _user_ref(uid)
        .collection(_SLEEP_SESSIONS)
        .order_by("startTimestamp", direction="DESCENDING")
    )
    return [d.to_dict() for d in ref.stream()]


async def get_sleep_records(uid: str, date: str | None = None) -> list[dict]:
    """Fetch sleep sessions for *uid*.

    *date* is an ISO-8601 date string (``YYYY-MM-DD``). When provided, only
    sessions whose ``startDate`` equals that day are returned. When ``None``,
    sessions whose ``startTime`` falls in the 24-hour window ending at the
    most recent session's start are returned (matches the Android
    ``getRecentSleepRecords``).
    """
    records = await asyncio.to_thread(_fetch_sleep_sessions_sync, uid)
    if not records:
        return []

    if date:
        return [
            r
            for r in records
            if r.get("startDate") == date or r.get("startTime", "").startswith(date)
        ]

    latest = records[0].get("startTime", "")
    try:
        latest_dt = datetime.fromisoformat(latest)
    except (ValueError, TypeError):
        return records[:1]

    cutoff = latest_dt - timedelta(hours=24)
    return [r for r in records if _parse_iso(r.get("startTime", ""), cutoff) >= cutoff]


async def get_sleep_history(uid: str, days: int = 30) -> list[dict]:
    """Return sleep sessions within the last *days* days."""
    cutoff = datetime.now(timezone.utc) - timedelta(days=days)
    all_records = await asyncio.to_thread(_fetch_sleep_sessions_sync, uid)
    results: list[dict] = []
    for r in all_records:
        st = _parse_iso(r.get("startTime", ""), cutoff)
        if st >= cutoff:
            results.append(r)
    return results


# ── Biometric records ───────────────────────────────────────────


def _fetch_biometrics_in_range_sync(
    uid: str, start: datetime, end: datetime
) -> list[dict]:
    """Query both the flat biometrics collection and the in-session
    subcollections (via a collection-group query scoped to this user), merge,
    and de-duplicate by document fingerprint.
    """
    db = _db()
    start_date = start.strftime("%Y-%m-%d")
    end_date = end.strftime("%Y-%m-%d")

    out: dict[tuple, dict] = {}

    # Flat samples (out-of-session).
    flat = (
        _user_ref(uid)
        .collection(_BIOMETRICS)
        .where(filter=FieldFilter("metricType", "in", list(_BIOMETRIC_TYPES)))
        .where(filter=FieldFilter("collectionDate", ">=", start_date))
        .where(filter=FieldFilter("collectionDate", "<=", end_date))
    )
    for d in flat.stream():
        data = d.to_dict()
        _collect_if_in_range(data, start, end, out)

    # In-session samples (collection group, filtered by userId).
    # This requires a composite index on the biometrics collection group.
    # Gracefully skip if the index is missing — flat biometrics still suffice.
    try:
        group = (
            db.collection_group(_BIOMETRICS)
            .where(filter=FieldFilter("userId", "==", uid))
            .where(filter=FieldFilter("metricType", "in", list(_BIOMETRIC_TYPES)))
            .where(filter=FieldFilter("collectionDate", ">=", start_date))
            .where(filter=FieldFilter("collectionDate", "<=", end_date))
        )
        for d in group.stream():
            data = d.to_dict()
            _collect_if_in_range(data, start, end, out)
    except Exception:
        pass  # index not yet created — proceed with flat biometrics

    return list(out.values())


def _collect_if_in_range(
    data: dict, start: datetime, end: datetime, out: dict[tuple, dict]
) -> None:
    ct = _parse_iso(data.get("collectionTime", ""), start)
    if not (start <= ct <= end):
        return
    key = (data.get("metricType"), data.get("collectionTime"), data.get("deviceMac"))
    out.setdefault(key, data)


async def get_biometric_records(uid: str, start: datetime, end: datetime) -> list[dict]:
    """Fetch biometric samples (HR, SpO2, HRV, BR, Temp, BP, Sugar) within
    *[start, end]*, unified across flat and in-session collections.
    """
    return await asyncio.to_thread(_fetch_biometrics_in_range_sync, uid, start, end)


# ── User profile ────────────────────────────────────────────────


def _get_user_profile_sync(uid: str) -> dict | None:
    doc = _user_ref(uid).get()
    return doc.to_dict() if doc.exists else None  # type: ignore[union-attr]


async def get_user_profile(uid: str) -> dict | None:
    return await asyncio.to_thread(_get_user_profile_sync, uid)


# ── Sync sessions (audit) ───────────────────────────────────────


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


# ── Active users (cron) ─────────────────────────────────────────


def _list_all_user_uids_sync() -> list[str]:
    return [doc.id for doc in _db().collection("users").stream()]


async def list_all_user_uids() -> list[str]:
    return await asyncio.to_thread(_list_all_user_uids_sync)


# ── Helpers ──────────────────────────────────────────────────────


def _parse_iso(value: str, fallback: datetime) -> datetime:
    try:
        dt = datetime.fromisoformat(value)
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        return dt
    except (ValueError, TypeError):
        return fallback


# ── Sleep score cache ────────────────────────────────────────────


def _get_cached_score_sync(uid: str, date_str: str) -> dict | None:
    doc = _user_ref(uid).collection(_SLEEP_SCORES).document(date_str).get()
    if not doc.exists:
        return None
    data = doc.to_dict()
    if data.get("algorithmVersion") != _ALGORITHM_VERSION:
        return None
    return data


async def get_cached_score(uid: str, date_str: str) -> dict | None:
    return await asyncio.to_thread(_get_cached_score_sync, uid, date_str)


def _write_score_cache_sync(uid: str, date_str: str, score: int, grade: str) -> None:
    from google.cloud.firestore_v1 import SERVER_TIMESTAMP

    _user_ref(uid).collection(_SLEEP_SCORES).document(date_str).set(
        {
            "score": score,
            "grade": grade,
            "computedAt": SERVER_TIMESTAMP,
            "algorithmVersion": _ALGORITHM_VERSION,
        }
    )


async def write_score_cache(uid: str, date_str: str, score: int, grade: str) -> None:
    await asyncio.to_thread(_write_score_cache_sync, uid, date_str, score, grade)
