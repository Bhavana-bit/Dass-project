"""Internal cron endpoint for scheduled report generation.

Triggered on the 1st and 15th of each month (UTC midnight) by the hosting
platform's cron scheduler.  Protected by a shared secret, not by Firebase
auth — no end-user token is involved.
"""

import logging
from datetime import datetime, timedelta, timezone

from fastapi import APIRouter, Depends

from app.auth import require_cron_secret
from app.services import data_validator, firestore_reader
from app.services.report_gen import generate_report

router = APIRouter(prefix="/api/v1/internal", tags=["cron"])
log = logging.getLogger(__name__)


@router.get("/cron/generate-reports", dependencies=[Depends(require_cron_secret)])
async def cron_generate_reports():
    """Iterate all users and generate a scheduled fortnightly report."""
    uids = await firestore_reader.list_all_user_uids()
    generated = 0
    skipped = 0

    for uid in uids:
        try:
            sleep_records = await firestore_reader.get_sleep_history(uid, days=15)
            if not sleep_records:
                skipped += 1
                continue

            sleep_records = await data_validator.validate_records(uid, sleep_records)
            if not sleep_records:
                skipped += 1
                continue

            end = datetime.now(timezone.utc)
            start = end - timedelta(days=15)
            biometrics = await firestore_reader.get_biometric_records(uid, start, end)
            profile = await firestore_reader.get_user_profile(uid)

            report_data = generate_report(
                sleep_records,
                biometrics,
                profile,
                lookback_days=15,
                report_type="scheduled",
            )
            await firestore_reader.write_report(uid, report_data)
            generated += 1
        except Exception:
            log.exception("Failed to generate report for user %s", uid)
            skipped += 1

    return {"generated": generated, "skipped": skipped}
