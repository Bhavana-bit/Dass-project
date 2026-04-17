"""SleepAlfa Analysis Backend — FastAPI application."""

import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware

from app.config import settings
from app.firebase import init_firebase
from app.routes import cron, insights, reports, screening, sdc, sleep_score

logging.basicConfig(level=logging.INFO)


@asynccontextmanager
async def lifespan(_app: FastAPI):
    init_firebase()
    logging.getLogger(__name__).info("Firebase initialised — backend ready.")
    yield


app = FastAPI(
    title="SleepAlfa Analysis API",
    version="0.1.0",
    lifespan=lifespan,
)

# CORS
origins = [o.strip() for o in settings.allowed_origins.split(",") if o.strip()]
app.add_middleware(
    CORSMiddleware,
    allow_origins=origins,
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# Routers
app.include_router(sleep_score.router)
app.include_router(screening.router)
app.include_router(insights.router)
app.include_router(reports.router)
app.include_router(cron.router)
app.include_router(sdc.router)


@app.get("/healthz", tags=["meta"])
async def health_check():
    return {"status": "ok"}
