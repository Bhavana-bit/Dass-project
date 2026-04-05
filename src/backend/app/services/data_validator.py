"""Validate health record integrity before computation.

Each record must reference a legitimate sync session that itself carries
device provenance metadata (``deviceMac``, ``deviceModel``, ``source``).
Records without a valid session are discarded — this prevents an attacker
from injecting hand-crafted documents and using the computed results to
reverse-engineer the scoring algorithm.
"""

from app.services import firestore_reader


async def validate_records(
    uid: str, records: list[dict]
) -> list[dict]:
    """Return only those *records* whose ``syncSessionId`` resolves to a
    legitimate sync session with proper device metadata.
    """
    if not records:
        return []

    # Collect unique session IDs
    session_ids: set[str] = set()
    for r in records:
        sid = r.get("syncSessionId")
        if sid:
            session_ids.add(sid)

    # Batch-fetch sessions
    valid_sessions: set[str] = set()
    for sid in session_ids:
        session = await firestore_reader.get_sync_session(uid, sid)
        if session and _is_legitimate(session):
            valid_sessions.add(sid)

    return [
        r for r in records
        if r.get("syncSessionId") in valid_sessions
    ]


def _is_legitimate(session: dict) -> bool:
    """A session is legitimate if it has device provenance fields.

    ``deviceModel`` may be empty for some devices, so only ``deviceMac``
    and ``source`` are strictly required.
    """
    return bool(
        session.get("deviceMac")
        and session.get("source")
    )
