# SleepAlfa Analysis Backend

Server-side sleep analysis, disorder screening, and report generation for
the SleepAlfa Android app.

## Architecture

The backend reads health data **directly from Firestore** via the Firebase
Admin SDK.  The Android app never sends raw data — it supplies only its
Firebase ID token (for user identity) and an App Check token (for device/app
attestation).  The backend fetches the authenticated user's records itself.

### Security layers

| # | Layer | Purpose |
|---|-------|---------|
| 1 | Firebase App Check (Play Integrity) | Blocks requests from non-genuine apps/devices |
| 2 | Firebase ID Token | Authenticates the user; determines whose data to read |
| 3 | Server-side data fetching | Client sends zero health data — nothing to intercept |
| 4 | Sync-session validation | Rejects records without legitimate device provenance |
| 5 | Per-user rate limiting | Prevents systematic probing |
| 6 | Minimal response surface | Returns only score + grade, not component breakdowns |

### Endpoints

| Method | Path | Auth | Description |
|--------|------|------|-------------|
| POST | `/api/v1/sleep-score` | ID token + App Check | Compute sleep score for a date |
| POST | `/api/v1/screening` | ID token + App Check | Screen for sleep disorders |
| POST | `/api/v1/insights` | ID token + App Check | Generate sleep anomaly insight cards |
| GET  | `/api/v1/sdc/state` | ID token + App Check | Get SDC enrollment + progress state |
| POST | `/api/v1/sdc/enroll` | ID token + App Check | Enroll into the 21-day SDC |
| POST | `/api/v1/sdc/checkin` | ID token + App Check | Submit today's 5-answer SDC check-in |
| GET  | `/api/v1/sdc/reminders` | ID token + App Check | Fetch non-responder reminder templates |
| POST | `/api/v1/reports/generate` | ID token + App Check | Generate an on-demand report |
| GET  | `/api/v1/reports` | ID token + App Check | List the user's reports |
| GET  | `/api/v1/reports/{id}` | ID token + App Check | Retrieve a specific report |
| GET  | `/api/v1/internal/cron/generate-reports` | Cron secret | Scheduled fortnightly reports |
| GET  | `/healthz` | None | Health check |

## Local development

```bash
cd src/backend

# Create a virtual environment
python -m venv .venv && source .venv/bin/activate

# Install dependencies
pip install -r requirements.txt

# Configure (copy and edit)
cp .env.example .env
# → set GOOGLE_APPLICATION_CREDENTIALS to your service-account JSON path
# → set CRON_SECRET to any value

# Run
uvicorn app.main:app --reload
```

Interactive API docs are available at `http://localhost:8000/docs`.

## Deployment

### Docker (Cloud Run, Railway, Render, etc.)

```bash
docker build -t sleepalfa-backend src/backend
docker run -p 8000:8000 \
  -e FIREBASE_PROJECT_ID=sleepalfa \
  -e GOOGLE_APPLICATION_CREDENTIALS=/secrets/sa.json \
  -e CRON_SECRET=your-secret \
  -v /path/to/sa.json:/secrets/sa.json:ro \
  sleepalfa-backend
```

### Vercel

The included `vercel.json` routes all `/api/*` requests to the FastAPI app
and configures the fortnightly cron job.

```bash
cd src/backend
vercel --prod
```

Set the following environment variables in the Vercel dashboard:
- `FIREBASE_SERVICE_ACCOUNT` — the service-account JSON as a single string
- `CRON_SECRET` — Vercel auto-sets this when cron jobs are configured
- `ENFORCE_APP_CHECK` — set to `true` once App Check is rolled out

## Current status

All analysis algorithms are **stubs** returning hardcoded data.  The
framework (auth, data access, validation, routing, deployment) is fully
wired.  Plug in real algorithms by editing the modules in `app/services/`.
