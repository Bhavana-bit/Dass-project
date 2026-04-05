"""Report endpoints — generate, list, and retrieve reports."""

from datetime import datetime, timedelta, timezone

from fastapi import APIRouter, Depends, HTTPException, status

from app.auth import AuthenticatedUser, require_auth
from app.config import settings
from app.models.requests import GenerateReportRequest
from app.models.responses import ReportDetail, ReportSection, ReportSummary
from app.rate_limit import RateLimiter
from app.services import data_validator, firestore_reader
from app.services.report_gen import generate_report

router = APIRouter(prefix="/api/v1/reports", tags=["reports"])
_limiter = RateLimiter(
    max_calls=settings.rate_limit_report_per_day, window_seconds=86400
)


@router.post("/generate", response_model=ReportSummary)
async def generate(
    body: GenerateReportRequest,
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

    report_data = generate_report(
        sleep_records,
        biometrics,
        profile,
        lookback_days=body.lookback_days,
        report_type="on_demand",
    )

    report_id = await firestore_reader.write_report(user.uid, report_data)
    return ReportSummary(
        report_id=report_id,
        generated_at=report_data.get("generatedAtIso"),
        report_type="on_demand",
    )


@router.get("", response_model=list[ReportSummary])
async def list_all(user: AuthenticatedUser = Depends(require_auth)):
    reports = await firestore_reader.list_reports(user.uid)
    return [
        ReportSummary(
            report_id=r["reportId"],
            generated_at=_extract_timestamp(r),
            report_type=r.get("reportType", "unknown"),
        )
        for r in reports
    ]


@router.get("/{report_id}", response_model=ReportDetail)
async def get_one(
    report_id: str,
    user: AuthenticatedUser = Depends(require_auth),
):
    report = await firestore_reader.get_report(user.uid, report_id)
    if not report:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Report not found.")
    return ReportDetail(
        report_id=report["reportId"],
        generated_at=_extract_timestamp(report),
        report_type=report.get("reportType", "unknown"),
        summary=report.get("summary", ""),
        sections=[
            ReportSection(title=s.get("title", ""), body=s.get("body", ""))
            for s in report.get("sections", [])
        ],
    )


def _extract_timestamp(doc: dict) -> str | None:
    ts = doc.get("generatedAtIso") or doc.get("generatedAt")
    if ts is None:
        return None
    if isinstance(ts, str):
        return ts
    # Firestore server timestamp comes as a datetime object
    if isinstance(ts, datetime):
        return ts.isoformat()
    return str(ts)
