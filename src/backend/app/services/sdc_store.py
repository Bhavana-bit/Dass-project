"""Persistence helpers for Sleep Discovery Challenge (SDC)."""

from __future__ import annotations

import asyncio
from datetime import date, datetime, timezone

from firebase_admin import firestore

from app.firebase import get_firestore_client

_SDC_COLLECTION = "sdc"
_SDC_DOC_ID = "current"
_TOTAL_DAYS = 21


def _doc_ref(uid: str):
    return (
        get_firestore_client()
        .collection("users")
        .document(uid)
        .collection(_SDC_COLLECTION)
        .document(_SDC_DOC_ID)
    )


def _today_iso_utc() -> str:
    return datetime.now(timezone.utc).date().isoformat()


def _day_index(enrollment_date_iso: str) -> int:
    start = date.fromisoformat(enrollment_date_iso)
    today = datetime.now(timezone.utc).date()
    return (today - start).days


def _load_state_sync(uid: str) -> dict | None:
    snap = _doc_ref(uid).get()
    if not snap.exists:
        return None
    state = snap.to_dict() or {}
    state["exists"] = True
    return state


async def load_state(uid: str) -> dict | None:
    return await asyncio.to_thread(_load_state_sync, uid)


def _enroll_sync(uid: str, payload: dict) -> dict:
    now_iso = datetime.now(timezone.utc).isoformat()
    state = {
        **payload,
        "enrollmentDate": _today_iso_utc(),
        "dailyScores": [None] * _TOTAL_DAYS,
        "createdAt": firestore.SERVER_TIMESTAMP,
        "updatedAt": firestore.SERVER_TIMESTAMP,
        "updatedAtIso": now_iso,
    }
    _doc_ref(uid).set(state, merge=True)
    state["dayIndex"] = 0
    state["totalScore"] = 0
    state["currentStreak"] = 0
    return state


async def enroll(uid: str, payload: dict) -> dict:
    return await asyncio.to_thread(_enroll_sync, uid, payload)


def _streak(scores: list[int | None]) -> int:
    i = len(scores) - 1
    while i >= 0 and scores[i] is None:
        i -= 1
    if i < 0:
        return 0

    streak = 0
    while i >= 0 and scores[i] is not None and scores[i] > 0:
        streak += 1
        i -= 1
    return streak


def _submit_checkin_sync(uid: str, answers: list[bool]) -> dict:
    snap = _doc_ref(uid).get()
    if not snap.exists:
        return {"ok": False, "reason": "not_enrolled"}

    state = snap.to_dict() or {}
    enrollment_date = state.get("enrollmentDate")
    if not enrollment_date:
        return {"ok": False, "reason": "invalid_state"}

    day_index = _day_index(enrollment_date)
    if day_index < 0:
        return {"ok": False, "reason": "before_start"}
    if day_index >= _TOTAL_DAYS:
        return {"ok": False, "reason": "challenge_complete"}

    daily_scores = list(state.get("dailyScores") or [None] * _TOTAL_DAYS)
    if len(daily_scores) < _TOTAL_DAYS:
        daily_scores.extend([None] * (_TOTAL_DAYS - len(daily_scores)))

    if daily_scores[day_index] is not None:
        return {"ok": False, "reason": "already_submitted"}

    day_score = sum(1 for x in answers if x)
    daily_scores[day_index] = day_score

    total_score = sum(x for x in daily_scores if isinstance(x, int))
    current_streak = _streak(daily_scores)

    update = {
        "dailyScores": daily_scores,
        "updatedAt": firestore.SERVER_TIMESTAMP,
        "updatedAtIso": datetime.now(timezone.utc).isoformat(),
        "lastSubmittedDayIndex": day_index,
        "lastSubmittedDate": _today_iso_utc(),
    }

    if day_index == _TOTAL_DAYS - 1:
        update["completedAt"] = firestore.SERVER_TIMESTAMP

    _doc_ref(uid).set(update, merge=True)

    return {
        "ok": True,
        "dayIndex": day_index,
        "dayScore": day_score,
        "totalScore": total_score,
        "currentStreak": current_streak,
        "dailyScores": daily_scores,
    }


async def submit_checkin(uid: str, answers: list[bool]) -> dict:
    return await asyncio.to_thread(_submit_checkin_sync, uid, answers)


def _summary_from_state(state: dict) -> dict:
    scores = list(state.get("dailyScores") or [None] * _TOTAL_DAYS)
    if len(scores) < _TOTAL_DAYS:
        scores.extend([None] * (_TOTAL_DAYS - len(scores)))
    total = sum(x for x in scores if isinstance(x, int))

    enrollment_date = state.get("enrollmentDate")
    if enrollment_date:
        day_index = _day_index(enrollment_date)
    else:
        day_index = -1

    return {
        "enrollmentDate": enrollment_date,
        "dayIndex": day_index,
        "dailyScores": scores,
        "totalScore": total,
        "currentStreak": _streak(scores),
        "profile": {
            "fullName": state.get("fullName"),
            "phone": state.get("phone"),
            "email": state.get("email"),
            "city": state.get("city"),
            "sleepQualityRating": state.get("sleepQualityRating"),
            "sleepIssues": state.get("sleepIssues", []),
            "averageHours": state.get("averageHours"),
            "commitment": state.get("commitment"),
            "travelConflict": state.get("travelConflict"),
            "primaryGoal": state.get("primaryGoal"),
        },
    }


async def get_state_summary(uid: str) -> dict | None:
    state = await load_state(uid)
    if not state:
        return None
    return _summary_from_state(state)
