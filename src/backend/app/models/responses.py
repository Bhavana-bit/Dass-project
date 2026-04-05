"""Response body schemas for the API."""

from pydantic import BaseModel


class SleepScoreResponse(BaseModel):
    score: int
    grade: str


class ScreeningResult(BaseModel):
    disorder: str
    risk_level: str
    recommendation: str


class ScreeningResponse(BaseModel):
    screenings: list[ScreeningResult]


class ReportSummary(BaseModel):
    report_id: str
    generated_at: str | None = None
    report_type: str  # "scheduled" or "on_demand"


class ReportSection(BaseModel):
    title: str
    body: str


class ReportDetail(BaseModel):
    report_id: str
    generated_at: str | None = None
    report_type: str
    summary: str
    sections: list[ReportSection]
