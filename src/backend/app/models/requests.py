"""Request body schemas for the API.

Field aliases use camelCase so the Android client can send either convention;
``populate_by_name`` keeps existing snake_case payloads working.
"""

from pydantic import BaseModel, Field, field_validator
from typing import Optional, Literal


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

class InsightData(BaseModel):
    """Single-night sleep metrics used by anomaly detectors."""

    sp_o2: Optional[float] = Field(None, alias="SpO2")
    br: Optional[float] = Field(None, alias="BR")
    hr_avg: Optional[float] = Field(None, alias="HRavg")
    total_sleep_minutes: Optional[int] = Field(None, alias="T")
    deep_sleep_minutes: Optional[int] = Field(None, alias="D")
    time_in_bed_minutes: Optional[int] = Field(None, alias="TIB")
    time_in_bed_alt: Optional[int] = Field(None, alias="timeInBed")
    bedtime_minutes: Optional[int] = Field(None, alias="bedtimeMinutes")
    wake_time_minutes: Optional[int] = Field(None, alias="wakeTimeMinutes")

    model_config = {"populate_by_name": True}


class InsightSleepRecord(BaseModel):
    """Per-night sleep record metadata."""

    wake_count: Optional[int] = Field(None, alias="wakeCount")
    wake_count_alt: Optional[int] = Field(None, alias="wake_count")

    model_config = {"populate_by_name": True}


class InsightsRequest(BaseModel):
    """Request payload for generating sleep insight cards."""

    data: InsightData
    sleep_record: InsightSleepRecord = Field(alias="sleepRecord")
    history: list[InsightData] = Field(default_factory=list)

    model_config = {"populate_by_name": True}
