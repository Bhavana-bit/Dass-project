"""POST /api/v1/sleep-score — compute the sleep score for a given date."""

from datetime import datetime, timedelta, timezone

from fastapi import APIRouter, Depends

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


@router.post("/sleep-score", response_model=SleepScoreResponse)
async def sleep_score(
    body: SleepScoreRequest,
    user: AuthenticatedUser = Depends(require_auth),
):
    _limiter.check(user.uid)

    # Resolve target date (default: yesterday UTC)
    if body.date:
        date_str = body.date
    else:
        yesterday = datetime.now(timezone.utc) - timedelta(days=1)
        date_str = yesterday.strftime("%Y-%m-%d")

    # Fetch data
    sleep_records = await firestore_reader.get_sleep_records(user.uid, date=date_str)
    if not sleep_records:
        return SleepScoreResponse(score=0, grade="No data")

    # Validate record integrity
    sleep_records = await data_validator.validate_records(user.uid, sleep_records)
    if not sleep_records:
        return SleepScoreResponse(score=0, grade="No data")

    # Fetch biometrics for the sleep window
    start_dt = datetime.fromisoformat(date_str + "T00:00:00+00:00")
    end_dt = start_dt + timedelta(days=1)
    biometrics = await firestore_reader.get_biometric_records(
        user.uid, start_dt, end_dt
    )

    # Fetch history for personalisation
    history = await firestore_reader.get_sleep_history(user.uid, days=30)

    # Fetch profile
    profile = await firestore_reader.get_user_profile(user.uid)

    score, grade = compute_sleep_score(sleep_records, biometrics, history, profile)
    return SleepScoreResponse(score=score, grade=grade)
