"""Request body schemas for the API."""

from pydantic import BaseModel, Field


class SleepScoreRequest(BaseModel):
    date: str | None = Field(
        None,
        description="ISO-8601 date (YYYY-MM-DD). Defaults to yesterday (UTC).",
    )


class ScreeningRequest(BaseModel):
    screening_type: str = Field(
        "all",
        description="'apnea', 'insomnia', or 'all'.",
    )
    lookback_days: int = Field(14, ge=1, le=90)


class GenerateReportRequest(BaseModel):
    lookback_days: int = Field(14, ge=1, le=90)
