"""Request body schemas for the API.

Field aliases use camelCase so the Android client can send either convention;
``populate_by_name`` keeps existing snake_case payloads working.
"""

from pydantic import BaseModel, Field, field_validator


class SleepScoreRequest(BaseModel):
    date: str | None = Field(
        None,
        description="ISO-8601 date (YYYY-MM-DD). Defaults to yesterday (UTC).",
    )

    @field_validator("date")
    @classmethod
    def validate_date_format(cls, v: str | None) -> str | None:
        if v is None:
            return v
        from datetime import date as date_cls

        try:
            date_cls.fromisoformat(v)
        except ValueError:
            raise ValueError("date must be a valid ISO-8601 date (YYYY-MM-DD)")
        return v


class ScreeningRequest(BaseModel):
    screening_type: str = Field(
        "all",
        alias="screeningType",
        description="'apnea', 'insomnia', or 'all'.",
    )
    lookback_days: int = Field(14, alias="lookbackDays", ge=1, le=90)

    model_config = {"populate_by_name": True}


class GenerateReportRequest(BaseModel):
    lookback_days: int = Field(14, alias="lookbackDays", ge=1, le=90)

    model_config = {"populate_by_name": True}
