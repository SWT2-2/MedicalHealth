"""Offline pytest fixtures for the RAG sidecar.

The tests run from the repository root (``python3 -m pytest -v ai-rag-sidecar/tests``), so the
sidecar package root is prepended to ``sys.path`` before importing ``app.main``.
"""

from __future__ import annotations

import importlib
import sys
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

SIDE_CAR_ROOT = Path(__file__).resolve().parents[1]
if str(SIDE_CAR_ROOT) not in sys.path:
    sys.path.insert(0, str(SIDE_CAR_ROOT))

app = importlib.import_module("app.main").app


@pytest.fixture(scope="session")
def client() -> TestClient:
    with TestClient(app) as test_client:
        yield test_client
