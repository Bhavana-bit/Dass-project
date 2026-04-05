"""Pydantic models mirroring the Firestore health-record schema.

Field names match the Android app's ``HealthRecords.kt`` data classes and the
Firestore document layout produced by ``FirestoreHealthRepository.recordToMap``.
"""

from pydantic import BaseModel, Field


class SleepPhase(BaseModel):
    type: str  # "deep", "light", "rem", "awake"
    duration_minutes: int = Field(alias="durationMinutes")
    start_timestamp: str | None = Field(None, alias="startTimestamp")

    model_config = {"populate_by_name": True}


class SleepRecord(BaseModel):
    start_time: str = Field(alias="startTime")
    end_time: str = Field(alias="endTime")
    sleep_duration_minutes: int = Field(alias="sleepDurationMinutes")
    deep_sleep_minutes: int = Field(0, alias="deepSleepMinutes")
    light_sleep_minutes: int = Field(0, alias="lightSleepMinutes")
    rem_minutes: int = Field(0, alias="remMinutes")
    wake_minutes: int = Field(0, alias="wakeMinutes")
    sleep_phases: list[SleepPhase] = Field([], alias="sleepPhases")
    sync_session_id: str | None = Field(None, alias="syncSessionId")
    collection_time: str | None = Field(None, alias="collectionTime")

    model_config = {"populate_by_name": True}


class BiometricReading(BaseModel):
    metric_type: str  # HEART_RATE | BLOOD_OXYGEN | HRV | BREATHING_RATE
    collection_time: str
    value: float  # bpm, %, ms, or breaths/min depending on type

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
            metric_type=mt,
            collection_time=doc.get("collectionTime", ""),
            value=val,
        )


class UserProfile(BaseModel):
    email: str | None = None
    username: str | None = None
    age: int | None = None
    weight_kg: float | None = None
    height_cm: int | None = None
    gender: str | None = None
