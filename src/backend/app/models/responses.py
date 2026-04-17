"""Response body schemas for the API.

Field aliases use camelCase to match the Android client's conventions and
the Firestore document schema.  ``populate_by_name`` lets internal Python
code use snake_case while FastAPI serialises with the camelCase alias.
"""

from pydantic import BaseModel, Field
from typing import Optional, Literal


class SleepScoreResponse(BaseModel):
    score: int
    grade: str


class ScreeningResult(BaseModel):
    disorder: str
    risk_level: str = Field(alias="riskLevel")
    recommendation: str

    model_config = {"populate_by_name": True}


class ScreeningResponse(BaseModel):
    screenings: list[ScreeningResult]


class ReportSummary(BaseModel):
    report_id: str = Field(alias="reportId")
    generated_at: str | None = Field(None, alias="generatedAt")
    report_type: str = Field(alias="reportType")  # "scheduled" or "on_demand"

    model_config = {"populate_by_name": True}


class ReportSection(BaseModel):
    title: str
    body: str


class ReportDetail(BaseModel):
    report_id: str = Field(alias="reportId")
    generated_at: str | None = Field(None, alias="generatedAt")
    report_type: str = Field(alias="reportType")
    summary: str
    sections: list[ReportSection]

    model_config = {"populate_by_name": True}


class InsightItem(BaseModel):
    severity: Literal["urgent", "attention", "well"]
    disorder: Literal["apnea", "insomnia"]
    title: str
    message: str
    questions: list[str]


class InsightsResponse(BaseModel):
    insights: list[InsightItem]