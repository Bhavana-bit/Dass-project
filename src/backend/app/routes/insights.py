"""POST /api/v1/insights - generate insight cards from submitted sleep data."""

from fastapi import APIRouter, Depends

from app.auth import AuthenticatedUser, require_auth
from app.models.requests import InsightsRequest
from app.models.responses import InsightItem, InsightsResponse
from app.services.sleep_insights import run_all_insights

router = APIRouter(prefix="/api/v1", tags=["insights"])


@router.post("/insights", response_model=InsightsResponse)
@router.post("/api/insights", response_model=InsightsResponse, include_in_schema=False)
async def get_insights(
    body: InsightsRequest,
    _user: AuthenticatedUser = Depends(require_auth),
):
    triggered = run_all_insights(
        body.data.model_dump(by_alias=True, exclude_none=True),
        body.sleep_record.model_dump(by_alias=True, exclude_none=True),
        [item.model_dump(by_alias=True, exclude_none=True) for item in body.history],
    )

    return InsightsResponse(
        insights=[
            InsightItem(
                severity=result["severity"],
                disorder=result["disorder"],
                title=result["title"],
                message=result["message"],
                questions=result["questions"],
            )
            for result in triggered
        ]
    )
