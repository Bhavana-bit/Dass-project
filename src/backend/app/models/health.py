"""Pydantic models mirroring the Firestore health data schema (v2).

Field names match the Firestore document layout produced by the ingest
pipeline (see ``data/ingest/FirestoreWriter.kt``).
"""

from pydantic import BaseModel, Field


class SleepPhase(BaseModel):
    sleep_type_label: str = Field(
        alias="sleepTypeLabel"
    )  # "deep", "light", "rem", "awake"
    duration_seconds: int = Field(alias="durationSeconds")
    start_timestamp: str | None = Field(None, alias="startTimestamp")

    model_config = {"populate_by_name": True}


class SleepRecord(BaseModel):
    start_time: str = Field(alias="startTime")
    end_time: str = Field(alias="endTime")
    sleep_duration_minutes: int = Field(alias="sleepDurationMinutes")
    deep_sleep_minutes: int = Field(0, alias="deepSleepMinutes")
    deep_sleep_count: int = Field(0, alias="deepSleepCount")
    light_sleep_minutes: int = Field(0, alias="lightSleepMinutes")
    light_sleep_count: int = Field(0, alias="lightSleepCount")
    rem_minutes: int = Field(0, alias="remMinutes")
    wake_minutes: int = Field(0, alias="wakeMinutes")
    wake_count: int = Field(0, alias="wakeCount")
    sleep_phases: list[SleepPhase] = Field([], alias="phases")
    sync_session_id: str | None = Field(None, alias="syncSessionId")

    model_config = {"populate_by_name": True}


class BiometricReading(BaseModel):
    metric_type: str = Field(
        alias="metricType"
    )  # HEART_RATE | BLOOD_OXYGEN | HRV | BREATHING_RATE
    collection_time: str = Field(alias="collectionTime")
    value: float  # bpm, %, ms, or breaths/min depending on type

    model_config = {"populate_by_name": True}

    @classmethod
    def from_firestore(cls, doc: dict) -> "BiometricReading":
        mt = doc.get("metricType", "")
        val: float = 0.0
        if mt == "HEART_RATE":
            val = float(doc.get("heartRate", 0))
        elif mt == "BLOOD_OXYGEN":
            val = float(doc.get("spo2", 0))
        elif mt == "HRV":
            val = float(doc.get("hrv", 0))
        elif mt == "BREATHING_RATE":
            val = float(doc.get("breathingRate", 0))
        return cls(
            metricType=mt,
            collectionTime=doc.get("collectionTime", ""),
            value=val,
        )


class UserProfile(BaseModel):
    email: str | None = None
    username: str | None = None
    date_of_birth: str | None = Field(None, alias="dateOfBirth")
    age: int | None = None  # legacy fallback; prefer dateOfBirth
    weight_kg: float | None = Field(None, alias="weightKg")
    height_cm: int | None = Field(None, alias="heightCm")
    gender: str | None = None

    model_config = {"populate_by_name": True}
