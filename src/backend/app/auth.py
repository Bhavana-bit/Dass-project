"""Authentication dependencies for FastAPI routes.

Two layers are verified on every request:
  1. Firebase ID Token  → proves the caller is an authenticated user.
  2. Firebase App Check → proves the request originates from the genuine app
     on an untampered device (Play Integrity on Android).

During development, App Check enforcement can be toggled off via the
``ENFORCE_APP_CHECK`` setting so that requests from tools like curl or
Postman are not rejected.
"""

from dataclasses import dataclass

from fastapi import Header, HTTPException, status
from firebase_admin import app_check, auth

from app.config import settings


@dataclass(frozen=True, slots=True)
class AuthenticatedUser:
    uid: str
    email: str | None


async def require_auth(
    authorization: str = Header(..., alias="Authorization"),
    x_firebase_appcheck: str | None = Header(None, alias="X-Firebase-AppCheck"),
) -> AuthenticatedUser:
    """Verify the caller's Firebase ID token and (optionally) App Check token.

    Returns an ``AuthenticatedUser`` on success; raises 401 otherwise.
    The error message is deliberately generic so as not to reveal which
    check failed.
    """
    # ── ID token ──
    scheme, _, token = authorization.partition(" ")
    if scheme.lower() != "bearer" or not token:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Invalid credentials.")

    try:
        decoded = auth.verify_id_token(token)
    except Exception:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Invalid credentials.")

    # ── App Check ──
    if settings.enforce_app_check:
        if not x_firebase_appcheck:
            raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Invalid credentials.")
        try:
            app_check.verify_token(x_firebase_appcheck)
        except Exception:
            raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Invalid credentials.")

    return AuthenticatedUser(uid=decoded["uid"], email=decoded.get("email"))


async def require_cron_secret(
    authorization: str = Header(..., alias="Authorization"),
) -> None:
    """Verify the shared cron secret for internal scheduled endpoints."""
    scheme, _, secret = authorization.partition(" ")
    if scheme.lower() != "bearer" or secret != settings.cron_secret:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Invalid credentials.")
