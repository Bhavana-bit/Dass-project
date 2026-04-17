#!/usr/bin/env python3
"""
One-time Firestore schema migration script.

Applies these changes to all existing data:
  1. users/{uid}:
     - age (int) → dateOfBirth (string "YYYY-01-01"), then deletes age
     - sleepGoals / occupation / healthConditions → canonical keys
     - lastSyncedAt backfilled from newest syncSession
  2. users/{uid}/healthRecords/{id}:
     - adds collectionTimestamp (native Firestore Timestamp)
     - adds collectionDate ("YYYY-MM-DD")
     - logs suspicious/invalid records
  3. users/{uid}/syncSessions/{id}:
     - adds syncStatus: "completed"

Usage:
    export GOOGLE_APPLICATION_CREDENTIALS=/path/to/serviceAccountKey.json
    python migrate_schema.py [--dry-run]
"""

import argparse
import sys
from datetime import datetime, timezone

import firebase_admin
from firebase_admin import credentials, firestore
from google.cloud.firestore_v1 import FieldFilter

# ── Canonical key mappings ───────────────────────────────────────

GOAL_KEY_MAP = {
    "Better Sleep Quality": "better_sleep",
    "Better Sleep": "better_sleep",
    "Consistent Schedule": "consistent_schedule",
    "Reduce Snoring": "reduce_snoring",
    "Manage Insomnia": "manage_insomnia",
    "Track Sleep Patterns": "track_patterns",
    "Track Patterns": "track_patterns",
    "Improve Daytime Energy": "improve_energy",
    "Improve Energy": "improve_energy",
}

OCCUPATION_KEY_MAP = {
    "Student": "student",
    "Office Worker": "office_worker",
    "Shift Worker": "shift_worker",
    "Remote Worker": "remote_worker",
    "Healthcare": "healthcare",
    "Other": "other",
}

CONDITION_KEY_MAP = {
    "Sleep Apnea": "sleep_apnea",
    "Insomnia": "insomnia",
    "Restless Legs Syndrome": "restless_legs",
    "Restless Legs": "restless_legs",
    "Narcolepsy": "narcolepsy",
    "Anxiety / Stress": "anxiety_stress",
    "Anxiety": "anxiety_stress",
    "None of the above": "none",
    "None": "none",
}

# ── ISO timestamp parsing ────────────────────────────────────────

ISO_FORMATS = [
    "%Y-%m-%dT%H:%M:%S%z",
    "%Y-%m-%dT%H:%M:%S",
    "%Y-%m-%d %H:%M:%S",
    "%Y-%m-%dT%H:%M:%SZ",
]


def parse_iso(ts_str: str) -> datetime | None:
    """Try multiple ISO formats and return a datetime or None."""
    if not ts_str:
        return None
    for fmt in ISO_FORMATS:
        try:
            return datetime.strptime(ts_str, fmt)
        except ValueError:
            continue
    # Handle +0530 style offsets (no colon)
    if len(ts_str) > 5 and ts_str[-5] in "+-" and ts_str[-4:].isdigit():
        fixed = ts_str[:-2] + ":" + ts_str[-2:]
        try:
            return datetime.fromisoformat(fixed)
        except ValueError:
            pass
    try:
        return datetime.fromisoformat(ts_str)
    except ValueError:
        return None


# ── Suspicious record detection ──────────────────────────────────

ZERO_VALUE_FIELDS = {
    "HEART_RATE": ["heartRate"],
    "BLOOD_OXYGEN": ["spo2"],
    "BLOOD_PRESSURE": ["systolic", "diastolic"],
    "HRV": ["hrv"],
    "TEMPERATURE": ["temperature"],
    "BREATHING_RATE": ["breathingRate"],
}


def check_suspicious(doc_id: str, data: dict) -> list[str]:
    """Return list of warning strings for this record."""
    warnings = []
    metric = data.get("metricType", "")
    fields = ZERO_VALUE_FIELDS.get(metric, [])
    for f in fields:
        val = data.get(f)
        if val is not None and (val == 0 or val == 0.0):
            warnings.append(f"{doc_id}: {metric}.{f} = 0 (suspicious)")
    return warnings


# ── Main migration logic ────────────────────────────────────────

def migrate(dry_run: bool = False):
    # Initialize Firebase Admin
    cred = credentials.ApplicationDefault()
    try:
        firebase_admin.get_app()
    except ValueError:
        firebase_admin.initialize_app(cred, {"projectId": "sleepalfa"})

    db = firestore.client()

    stats = {
        "users_processed": 0,
        "users_updated": 0,
        "health_records_processed": 0,
        "health_records_updated": 0,
        "health_records_parse_failed": 0,
        "sync_sessions_updated": 0,
        "suspicious_records": [],
    }

    print("=" * 60)
    print(f"  Firestore Schema Migration {'(DRY RUN)' if dry_run else '(LIVE)'}")
    print("=" * 60)

    users_ref = db.collection("users")
    user_docs = list(users_ref.stream())
    print(f"\nFound {len(user_docs)} user(s)\n")

    for user_doc in user_docs:
        uid = user_doc.id
        data = user_doc.to_dict()
        stats["users_processed"] += 1
        print(f"── User: {uid} ({data.get('username', data.get('email', '?'))}) ──")

        user_updates = {}

        # ─── 1. age → dateOfBirth ───
        age = data.get("age")
        existing_dob = data.get("dateOfBirth")
        if age is not None and not existing_dob:
            current_year = datetime.now().year
            birth_year = current_year - int(age)
            dob = f"{birth_year}-01-01"
            user_updates["dateOfBirth"] = dob
            user_updates["age"] = firestore.DELETE_FIELD
            print(f"  age={age} → dateOfBirth={dob} (age field will be deleted)")
        elif existing_dob:
            print(f"  dateOfBirth already set: {existing_dob}")
        else:
            print("  no age or dateOfBirth found")

        # ─── 2. Canonical keys for sleepGoals ───
        goals = data.get("sleepGoals")
        if goals and isinstance(goals, list):
            mapped = []
            for g in goals:
                key = GOAL_KEY_MAP.get(g, g)
                mapped.append(key)
            if mapped != goals:
                user_updates["sleepGoals"] = mapped
                print(f"  sleepGoals: {goals} → {mapped}")
            else:
                print(f"  sleepGoals already canonical: {goals}")

        # ─── 3. Canonical key for occupation ───
        occ = data.get("occupation")
        if occ and isinstance(occ, str):
            key = OCCUPATION_KEY_MAP.get(occ, occ)
            if key != occ:
                user_updates["occupation"] = key
                print(f"  occupation: '{occ}' → '{key}'")
            else:
                print(f"  occupation already canonical: '{occ}'")

        # ─── 4. Canonical keys for healthConditions ───
        conditions = data.get("healthConditions")
        if conditions and isinstance(conditions, list):
            mapped = []
            for c in conditions:
                key = CONDITION_KEY_MAP.get(c, c)
                mapped.append(key)
            if mapped != conditions:
                user_updates["healthConditions"] = mapped
                print(f"  healthConditions: {conditions} → {mapped}")
            else:
                print(f"  healthConditions already canonical: {conditions}")

        # ─── 5. lastSyncedAt from newest syncSession ───
        existing_last = data.get("lastSyncedAt")
        if not existing_last:
            sessions = list(
                users_ref.document(uid)
                .collection("syncSessions")
                .order_by("syncedAt", direction="DESCENDING")
                .limit(1)
                .stream()
            )
            if sessions:
                latest_synced = sessions[0].to_dict().get("syncedAt")
                if latest_synced:
                    user_updates["lastSyncedAt"] = latest_synced
                    print(f"  lastSyncedAt backfilled: {latest_synced}")
                else:
                    print("  newest syncSession has no syncedAt")
            else:
                print("  no syncSessions found, skipping lastSyncedAt")
        else:
            print(f"  lastSyncedAt already set: {existing_last}")

        # Apply user doc updates
        if user_updates:
            if not dry_run:
                users_ref.document(uid).update(user_updates)
            stats["users_updated"] += 1
            print(f"  → user doc updated ({len(user_updates)} field(s))")
        else:
            print("  → user doc: no changes needed")

        # ─── 6. Health records: add collectionTimestamp + collectionDate ───
        hr_ref = users_ref.document(uid).collection("healthRecords")
        hr_docs = list(hr_ref.stream())
        print(f"\n  Health records: {len(hr_docs)}")

        batch_updates = []
        for hr_doc in hr_docs:
            hr_data = hr_doc.to_dict()
            stats["health_records_processed"] += 1

            # Check for suspicious values
            warnings = check_suspicious(hr_doc.id, hr_data)
            stats["suspicious_records"].extend(warnings)

            # Skip if already migrated
            if hr_data.get("collectionTimestamp") and hr_data.get("collectionDate"):
                continue

            ct_str = hr_data.get("collectionTime", "")
            update = {}

            if ct_str:
                dt = parse_iso(ct_str)
                if dt:
                    if not hr_data.get("collectionTimestamp"):
                        update["collectionTimestamp"] = dt
                    if not hr_data.get("collectionDate"):
                        update["collectionDate"] = ct_str[:10]
                else:
                    stats["health_records_parse_failed"] += 1
                    print(f"    WARN: cannot parse collectionTime '{ct_str}' in {hr_doc.id}")
            else:
                stats["health_records_parse_failed"] += 1
                print(f"    WARN: empty collectionTime in {hr_doc.id}")

            if update:
                batch_updates.append((hr_doc.reference, update))

        # Batch-write health record updates (500 per batch)
        if batch_updates:
            for i in range(0, len(batch_updates), 400):
                chunk = batch_updates[i : i + 400]
                if not dry_run:
                    batch = db.batch()
                    for ref, upd in chunk:
                        batch.update(ref, upd)
                    batch.commit()
                stats["health_records_updated"] += len(chunk)
            print(f"  → {len(batch_updates)} health record(s) updated")
        else:
            print("  → health records: no changes needed")

        # ─── 7. Sync sessions: add syncStatus ───
        ss_ref = users_ref.document(uid).collection("syncSessions")
        ss_docs = list(ss_ref.stream())
        ss_updates = 0
        for ss_doc in ss_docs:
            ss_data = ss_doc.to_dict()
            if not ss_data.get("syncStatus"):
                if not dry_run:
                    ss_doc.reference.update({"syncStatus": "completed"})
                ss_updates += 1
        stats["sync_sessions_updated"] += ss_updates
        print(f"  → {ss_updates} syncSession(s) updated with syncStatus='completed'")
        print()

    # ─── Summary ───
    print("=" * 60)
    print("  MIGRATION SUMMARY")
    print("=" * 60)
    print(f"  Users processed:          {stats['users_processed']}")
    print(f"  Users updated:            {stats['users_updated']}")
    print(f"  Health records processed:  {stats['health_records_processed']}")
    print(f"  Health records updated:    {stats['health_records_updated']}")
    print(f"  Health records parse fail: {stats['health_records_parse_failed']}")
    print(f"  Sync sessions updated:     {stats['sync_sessions_updated']}")
    print(f"  Suspicious records:        {len(stats['suspicious_records'])}")

    if stats["suspicious_records"]:
        print("\n  ── Suspicious records ──")
        for w in stats["suspicious_records"]:
            print(f"    ⚠ {w}")

    if dry_run:
        print("\n  *** DRY RUN — no changes were written ***")
    else:
        print("\n  ✓ Migration complete.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Firestore schema migration")
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Preview changes without writing to Firestore",
    )
    args = parser.parse_args()
    migrate(dry_run=args.dry_run)
