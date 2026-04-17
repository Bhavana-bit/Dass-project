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
