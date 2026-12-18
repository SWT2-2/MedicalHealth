# Optional Phase 2 sidecar: Python FastAPI + LangChain/LangGraph triage orchestration.
# Runs as a non-root user on port 8120 and is only published on the loopback interface by compose.
FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1

WORKDIR /app

# Create the runtime user first: the uid stays stable across rebuilds and the image never runs as root.
RUN groupadd --system --gid 10001 sidecar \
    && useradd --system --uid 10001 --gid sidecar --home-dir /app --shell /usr/sbin/nologin sidecar

# Runtime dependencies only; requirements-dev.txt (pytest) is intentionally excluded by .dockerignore.
COPY requirements.txt ./
RUN pip install --no-cache-dir -r requirements.txt

COPY --chown=sidecar:sidecar app ./app

USER sidecar

EXPOSE 8120

# The slim image has no curl, so the probe uses the interpreter that is already present.
HEALTHCHECK --interval=15s --timeout=5s --start-period=15s --retries=5 \
    CMD python -c "import sys, urllib.request; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8120/health', timeout=4).status == 200 else 1)"

CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8120"]