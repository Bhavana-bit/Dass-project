"""POST /api/v1/screening — screen for sleep disorders."""

from datetime import datetime, timedelta, timezone

from fastapi import APIRouter, Depends

from app.auth import AuthenticatedUser, require_auth
from app.config import settings
from app.models.requests import ScreeningRequest
from app.models.responses import ScreeningResponse, ScreeningResult
from app.rate_limit import RateLimiter
from app.services import data_validator, firestore_reader
from app.services.screening import screen_for_disorders

router = APIRouter(prefix="/api/v1", tags=["screening"])
_limiter = RateLimiter(
    max_calls=settings.rate_limit_screening_per_hour, window_seconds=3600
)


@router.post("/screening", response_model=ScreeningResponse)
async def screening(
    body: ScreeningRequest,
    user: AuthenticatedUser = Depends(require_auth),
):
    _limiter.check(user.uid)

    end = datetime.now(timezone.utc)
    start = end - timedelta(days=body.lookback_days)

    sleep_records = await firestore_reader.get_sleep_history(
        user.uid, days=body.lookback_days
    )
    sleep_records = await data_validator.validate_records(user.uid, sleep_records)

    biometrics = await firestore_reader.get_biometric_records(user.uid, start, end)

    profile = await firestore_reader.get_user_profile(user.uid)

    results = screen_for_disorders(
        sleep_records, biometrics, profile, body.screening_type
    )
    return ScreeningResponse(
        screenings=[
            ScreeningResult(
                disorder=r.disorder,
                risk_level=r.risk_level,
                recommendation=r.recommendation,
            )
            for r in results
        ]
    )
