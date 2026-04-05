"""Pydantic models mirroring the Firestore health-record schema.

Field names match the Android app's ``HealthRecords.kt`` data classes and the
Firestore document layout produced by ``FirestoreHealthRepository.recordToMap``.
"""

from pydantic import BaseModel


class SleepPhase(BaseModel):
    type: str  # "deep", "light", "rem", "awake"
    duration_minutes: int
    start_timestamp: str | None = None

    class Config:
        populate_by_name = True


class SleepRecord(BaseModel):
    start_time: str
    end_time: str
    sleep_duration_minutes: int
    deep_sleep_minutes: int = 0
    light_sleep_minutes: int = 0
    rem_minutes: int = 0
    wake_minutes: int = 0
    sleep_phases: list[SleepPhase] = []
    sync_session_id: str | None = None
    collection_time: str | None = None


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
