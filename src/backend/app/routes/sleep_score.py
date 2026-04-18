"""POST /api/v1/sleep-score — compute (+ cache) the sleep score for a given date."""

from datetime import datetime, timedelta, timezone

from fastapi import APIRouter, Depends
from pydantic import BaseModel, Field, field_validator

from app.auth import AuthenticatedUser, require_auth
from app.config import settings
from app.models.requests import SleepScoreRequest
from app.models.responses import SleepScoreResponse
from app.rate_limit import RateLimiter
from app.services import data_validator, firestore_reader
from app.services.sleep_score import compute_sleep_score

router = APIRouter(prefix="/api/v1", tags=["sleep-score"])
_limiter = RateLimiter(
    max_calls=settings.rate_limit_score_per_hour, window_seconds=3600
)


# ── Request / response models for the batch endpoint ────────────


class BatchSleepScoreRequest(BaseModel):
    dates: list[str] = Field(
        ..., max_length=7,
        description="List of ISO-8601 dates (YYYY-MM-DD). Max 7.",
    )

    @field_validator("dates")
    @classmethod
    def validate_dates(cls, v: list[str]) -> list[str]:
        from datetime import date as date_cls
        for d in v:
            try:
                date_cls.fromisoformat(d)
            except ValueError:
                raise ValueError(f"Invalid date: {d}")
        return v


class BatchScoreItem(BaseModel):
    date: str
    score: int
    grade: str


class BatchSleepScoreResponse(BaseModel):
    scores: list[BatchScoreItem]


# ── Helper: cluster sessions by temporal proximity ──────────────

_MAX_GAP_MS = 4 * 3600_000  # 4 hours — sessions farther apart are separate nights


def _pick_primary_cluster(records: list[dict]) -> list[dict]:
    """Group *records* into clusters of sessions within 4 hours of each other
    and return the cluster with the highest total sleep minutes.

    When a UTC date spans two local sleep nights (e.g. a leftover morning
    session from the previous night + the current night's sessions), only
    the dominant cluster is used for scoring.
    """
    if len(records) <= 1:
        return records

    def _start_ms(r: dict) -> int | None:
        v = r.get("startTimeMs") or r.get("startTime")
        if isinstance(v, (int, float)):
            return int(v)
        if isinstance(v, str):
            try:
                dt = datetime.fromisoformat(v.strip().replace("Z", "+00:00"))
                return int(dt.timestamp() * 1000)
            except ValueError:
                return None
        if isinstance(v, datetime):
            dt = v if v.tzinfo else v.replace(tzinfo=timezone.utc)
            return int(dt.timestamp() * 1000)
        # Fallback: try startTimestamp (Firestore Timestamp → datetime)
        ts = r.get("startTimestamp")
        if isinstance(ts, datetime):
            dt = ts if ts.tzinfo else ts.replace(tzinfo=timezone.utc)
            return int(dt.timestamp() * 1000)
        return None

    def _end_ms(r: dict) -> int | None:
        v = r.get("endTimeMs") or r.get("endTime")
        if isinstance(v, (int, float)):
            return int(v)
        if isinstance(v, str):
            try:
                dt = datetime.fromisoformat(v.strip().replace("Z", "+00:00"))
                return int(dt.timestamp() * 1000)
            except ValueError:
                return None
        if isinstance(v, datetime):
            dt = v if v.tzinfo else v.replace(tzinfo=timezone.utc)
            return int(dt.timestamp() * 1000)
        ts = r.get("endTimestamp")
        if isinstance(ts, datetime):
            dt = ts if ts.tzinfo else ts.replace(tzinfo=timezone.utc)
            return int(dt.timestamp() * 1000)
        return None

    # Sort by start time; drop records with unparseable timestamps
    timed = [(r, _start_ms(r), _end_ms(r)) for r in records]
    timed = [(r, s, e) for r, s, e in timed if s is not None and e is not None]
    if not timed:
        return records  # can't cluster, fall through to scorer
    timed.sort(key=lambda t: t[1])

    clusters: list[list[dict]] = [[timed[0][0]]]
    prev_end = timed[0][2]
    for r, s, e in timed[1:]:
        if s - prev_end <= _MAX_GAP_MS:
            clusters[-1].append(r)
        else:
            clusters.append([r])
        prev_end = max(prev_end, e)

    # Pick the cluster with the most total sleep minutes
    def _total_min(cluster: list[dict]) -> float:
        return sum(
            r.get("sleepDurationMinutes") or r.get("totalMin") or 0
            for r in cluster
        )

    return max(clusters, key=_total_min)


# ── Helper: compute or retrieve a single date's score ───────────


async def _score_for_date(uid: str, date_str: str) -> tuple[int, str]:
    """Return (score, grade) for *date_str*, using cache when possible."""
    cached = await firestore_reader.get_cached_score(uid, date_str)
    if cached is not None:
        return cached["score"], cached["grade"]

    sleep_records = await firestore_reader.get_sleep_records(uid, date=date_str)
    if not sleep_records:
        return 0, "No data"

    sleep_records = await data_validator.validate_records(uid, sleep_records)
    if not sleep_records:
        return 0, "No data"

    # When a UTC date spans two local sleep nights, only score the dominant
    # cluster of temporally contiguous sessions (gap < 4 h).
    sleep_records = _pick_primary_cluster(sleep_records)

    start_dt = datetime.fromisoformat(date_str + "T00:00:00+00:00")
    end_dt = start_dt + timedelta(days=1)
    biometrics = await firestore_reader.get_biometric_records(uid, start_dt, end_dt)
    history = await firestore_reader.get_sleep_history(uid, days=30)
    profile = await firestore_reader.get_user_profile(uid)

    score, grade = compute_sleep_score(sleep_records, biometrics, history, profile)

    # Cache only real scores (not "No data")
    if score > 0:
        await firestore_reader.write_score_cache(uid, date_str, score, grade)

    return score, grade


# ── Endpoints ────────────────────────────────────────────────────


@router.post("/sleep-score", response_model=SleepScoreResponse)
async def sleep_score(
    body: SleepScoreRequest,
    user: AuthenticatedUser = Depends(require_auth),
):
    _limiter.check(user.uid)

    if body.date:
        date_str = body.date
    else:
        yesterday = datetime.now(timezone.utc) - timedelta(days=1)
        date_str = yesterday.strftime("%Y-%m-%d")

    score, grade = await _score_for_date(user.uid, date_str)
    return SleepScoreResponse(score=score, grade=grade)


@router.post("/sleep-score/batch", response_model=BatchSleepScoreResponse)
async def batch_sleep_score(
    body: BatchSleepScoreRequest,
    user: AuthenticatedUser = Depends(require_auth),
):
    _limiter.check(user.uid)

    items: list[BatchScoreItem] = []
    for date_str in body.dates:
        score, grade = await _score_for_date(user.uid, date_str)
        items.append(BatchScoreItem(date=date_str, score=score, grade=grade))

    return BatchSleepScoreResponse(scores=items)
