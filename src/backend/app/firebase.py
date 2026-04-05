"""Firebase Admin SDK initialisation.

Supports three credential strategies (chosen automatically):
1. GOOGLE_APPLICATION_CREDENTIALS env var pointing to a service-account JSON file.
2. FIREBASE_SERVICE_ACCOUNT env var containing the JSON string (for Vercel / similar).
3. Application Default Credentials (when running on GCP).
"""

import json

import firebase_admin
from firebase_admin import credentials, firestore

from app.config import settings

_app: firebase_admin.App | None = None


def init_firebase() -> None:
    global _app
    if _app is not None:
        return

    cred = None
    if settings.firebase_service_account:
        info = json.loads(settings.firebase_service_account)
        cred = credentials.Certificate(info)

    options = {"projectId": settings.firebase_project_id}

    if cred:
        _app = firebase_admin.initialize_app(cred, options)
    else:
        # Falls back to GOOGLE_APPLICATION_CREDENTIALS or ADC
        _app = firebase_admin.initialize_app(options=options)


def get_firestore_client() -> firestore.firestore.Client:
    """Return the Firestore client, initialising Firebase if needed."""
    if _app is None:
        init_firebase()
    return firestore.client()
