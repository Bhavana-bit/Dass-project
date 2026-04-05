"""Simple in-memory sliding-window rate limiter.

Each ``RateLimiter`` instance tracks calls per (user, endpoint) pair.  This
is perfectly adequate for single-instance deployments; swap to a Redis-backed
store if running multiple replicas.
"""

import time
from collections import defaultdict
from threading import Lock

from fastapi import HTTPException, status


class RateLimiter:
    """Create one instance per (endpoint, window, max_calls) combination."""

    def __init__(self, max_calls: int, window_seconds: int) -> None:
        self._max = max_calls
        self._window = window_seconds
        self._calls: dict[str, list[float]] = defaultdict(list)
        self._lock = Lock()

    def check(self, uid: str) -> None:
        """Raise 429 if *uid* has exceeded the rate limit."""
        now = time.monotonic()
        with self._lock:
            timestamps = self._calls[uid]
            # Evict entries outside the window
            cutoff = now - self._window
            self._calls[uid] = [t for t in timestamps if t > cutoff]
            if len(self._calls[uid]) >= self._max:
                raise HTTPException(
                    status.HTTP_429_TOO_MANY_REQUESTS,
                    "Rate limit exceeded. Please try again later.",
                )
            self._calls[uid].append(now)
