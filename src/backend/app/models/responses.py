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


class SdcProfileSummary(BaseModel):
    full_name: str | None = Field(None, alias="fullName")
    phone: str | None = None
    email: str | None = None
    city: str | None = None
    sleep_quality_rating: str | None = Field(None, alias="sleepQualityRating")
    sleep_issues: list[str] = Field(default_factory=list, alias="sleepIssues")
    average_hours: str | None = Field(None, alias="averageHours")
    commitment: str | None = None
    travel_conflict: str | None = Field(None, alias="travelConflict")
    primary_goal: str | None = Field(None, alias="primaryGoal")

    model_config = {"populate_by_name": True}


class SdcStateResponse(BaseModel):
    enrolled: bool
    enrollment_date: str | None = Field(None, alias="enrollmentDate")
    day_index: int | None = Field(None, alias="dayIndex")
    daily_scores: list[int | None] = Field(default_factory=list, alias="dailyScores")
    total_score: int | None = Field(None, alias="totalScore")
    current_streak: int | None = Field(None, alias="currentStreak")
    profile: SdcProfileSummary | None = None

    model_config = {"populate_by_name": True}


class SdcCheckinResponse(BaseModel):
    submitted: bool
    day_index: int = Field(alias="dayIndex")
    day_score: int = Field(alias="dayScore")
    total_score: int = Field(alias="totalScore")
    current_streak: int = Field(alias="currentStreak")
    daily_scores: list[int | None] = Field(alias="dailyScores")

    model_config = {"populate_by_name": True}


class SdcReminderTemplatesResponse(BaseModel):
    first_reminder: str = Field(alias="firstReminder")
    second_reminder: str = Field(alias="secondReminder")
    reactivation: str
    inactive_2_plus_days: str = Field(alias="inactive2PlusDays")

    model_config = {"populate_by_name": True}