"""Application configuration loaded from environment variables."""

from pydantic_settings import BaseSettings


class Settings(BaseSettings):
    # Firebase
    firebase_project_id: str = "sleepalfa"
    firebase_service_account: str | None = None  # JSON string (optional)

    # Cron endpoint secret
    cron_secret: str = "change-me"

    # CORS
    allowed_origins: str = "http://localhost:3000"

    # Rate limits
    rate_limit_score_per_hour: int = 10
    rate_limit_screening_per_hour: int = 10
    rate_limit_report_per_day: int = 3

    # App Check enforcement — disabled during development
    enforce_app_check: bool = False

    model_config = {"env_file": ".env", "env_file_encoding": "utf-8"}


settings = Settings()
