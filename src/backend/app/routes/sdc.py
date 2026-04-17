"""SDC backend endpoints (enroll, state, daily check-in, reminders)."""

from fastapi import APIRouter, Depends, HTTPException

from app.auth import AuthenticatedUser, require_auth
from app.models.requests import SdcCheckinRequest, SdcEnrollmentRequest
from app.models.responses import (
    SdcCheckinResponse,
    SdcReminderTemplatesResponse,
    SdcStateResponse,
)
from app.services import sdc_store

router = APIRouter(prefix="/api/v1/sdc", tags=["sdc"])


@router.get("/state", response_model=SdcStateResponse)
async def get_sdc_state(user: AuthenticatedUser = Depends(require_auth)):
    state = await sdc_store.get_state_summary(user.uid)
    if state is None:
        return SdcStateResponse(enrolled=False)
    return SdcStateResponse(enrolled=True, **state)


@router.post("/enroll", response_model=SdcStateResponse)
async def enroll_sdc(
    body: SdcEnrollmentRequest,
    user: AuthenticatedUser = Depends(require_auth),
):
    payload = body.model_dump(by_alias=False)
    await sdc_store.enroll(user.uid, payload)
    state = await sdc_store.get_state_summary(user.uid)
    return SdcStateResponse(enrolled=True, **(state or {}))


@router.post("/checkin", response_model=SdcCheckinResponse)
async def submit_sdc_checkin(
    body: SdcCheckinRequest,
    user: AuthenticatedUser = Depends(require_auth),
):
    result = await sdc_store.submit_checkin(user.uid, body.answers)
    if not result.get("ok"):
        raise HTTPException(status_code=400, detail=result.get("reason", "checkin_failed"))

    return SdcCheckinResponse(
        submitted=True,
        day_index=result["dayIndex"],
        day_score=result["dayScore"],
        total_score=result["totalScore"],
        current_streak=result["currentStreak"],
        daily_scores=result["dailyScores"],
    )


@router.get("/reminders", response_model=SdcReminderTemplatesResponse)
async def get_reminder_templates(user: AuthenticatedUser = Depends(require_auth)):
    state = await sdc_store.get_state_summary(user.uid)
    name = "there"
    if state and state.get("profile", {}).get("fullName"):
        name = state["profile"]["fullName"]

    return SdcReminderTemplatesResponse(
        first_reminder=(
            f"Hey {name}, just a quick reminder to complete your SleepAlfa check-in for today. "
            "It takes less than a minute — and consistency is what drives real change. "
            "Reply YES/NO anytime today."
        ),
        second_reminder=(
            f"Hey {name}, don't miss today's check-in — even one small step keeps you on track. "
            "Reply with your YES/NO whenever you can. You've got this."
        ),
        reactivation=(
            f"Hey {name}, we missed your check-in yesterday — and that's okay. "
            "What matters is getting back on track today. "
            "Don't let one miss turn into two — let's continue the journey."
        ),
        inactive_2_plus_days=(
            f"Hey {name}, we noticed you've been inactive for a couple of days. "
            "Most people drop off not because they can't do it — but because they lose momentum. "
            "Let's restart today. Even small steps count."
        ),
    )
