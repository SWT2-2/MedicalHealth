"""Shared DeepSeek chat-client factory for the LangGraph sidecars.

Both the triage graph (``app.graph``) and the prescription graph (``app.prescription_graph``) need the
same optional DeepSeek client, so the construction lives here instead of being duplicated. The
factory is deliberately failure-tolerant: a missing ``DEEPSEEK_API_KEY``, a missing optional
``langchain_openai`` package or a malformed timeout override must never raise, because every graph
keeps a deterministic clinical rule set as its safety net.

Environment contract (identical to the legacy ``app.graph._llm_client``):

* ``DEEPSEEK_API_KEY`` - required; without it the factory returns ``None``.
* ``DEEPSEEK_MODEL`` - defaults to ``deepseek-chat``.
* ``DEEPSEEK_BASE_URL`` - defaults to ``https://api.deepseek.com``.
* ``DEEPSEEK_THINKING_ENABLED`` - optional ``true``/``false`` toggling the thinking extension.
* ``DEEPSEEK_TIMEOUT_SECONDS`` - default client timeout when the caller passes ``timeout_seconds=None``.
"""

from __future__ import annotations

import os
from typing import Any

DEFAULT_DEEPSEEK_BASE_URL = "https://api.deepseek.com"
DEFAULT_DEEPSEEK_MODEL = "deepseek-chat"
DEFAULT_LLM_TIMEOUT_SECONDS = 5.0

_THINKING_DISABLED = ("false", "0", "off", "disabled")
_THINKING_ENABLED = ("true", "1", "on", "enabled")


def deepseek_api_key() -> str:
    """Return the configured API key, stripped, or an empty string when unset."""
    return (os.getenv("DEEPSEEK_API_KEY") or "").strip()


def is_deepseek_configured() -> bool:
    """Whether an API key is present (the LLM round is optional either way)."""
    return bool(deepseek_api_key())


def _env_timeout(default: float) -> float:
    raw = (os.getenv("DEEPSEEK_TIMEOUT_SECONDS") or "").strip()
    if not raw:
        return default
    try:
        value = float(raw)
    except ValueError:
        return default
    return value if value > 0 else default


def _resolve_timeout(timeout_seconds: float | None) -> float:
    if timeout_seconds is None:
        return _env_timeout(DEFAULT_LLM_TIMEOUT_SECONDS)
    try:
        value = float(timeout_seconds)
    except (TypeError, ValueError):
        return DEFAULT_LLM_TIMEOUT_SECONDS
    return value if value > 0 else DEFAULT_LLM_TIMEOUT_SECONDS


def _thinking_payload() -> dict[str, Any] | None:
    thinking_env = (os.getenv("DEEPSEEK_THINKING_ENABLED") or "").strip().lower()
    if thinking_env in _THINKING_DISABLED:
        return {"thinking": {"type": "disabled"}}
    if thinking_env in _THINKING_ENABLED:
        return {"thinking": {"type": "enabled"}}
    return None


def build_deepseek_llm(timeout_seconds: float | None = None) -> Any | None:
    """Build the optional DeepSeek chat client, or ``None`` when it is not configured.

    ``timeout_seconds`` lets a caller impose a tighter per-node budget than the process-wide
    ``DEEPSEEK_TIMEOUT_SECONDS`` (the prescription graph caps the review round at 2.8 seconds by
    default so the Java 5000 ms HTTP read timeout is never reached).
    """
    api_key = deepseek_api_key()
    if not api_key:
        return None
    try:
        from langchain_openai import ChatOpenAI
    except ImportError:  # pragma: no cover - only when the optional package is missing
        return None

    kwargs: dict[str, Any] = {
        "model": os.getenv("DEEPSEEK_MODEL", DEFAULT_DEEPSEEK_MODEL),
        "api_key": api_key,
        "base_url": os.getenv("DEEPSEEK_BASE_URL", DEFAULT_DEEPSEEK_BASE_URL),
        "temperature": 0.0,
        "timeout": _resolve_timeout(timeout_seconds),
        "max_retries": 0,
    }
    extra_body = _thinking_payload()
    if extra_body is not None:
        kwargs["extra_body"] = extra_body
    return ChatOpenAI(**kwargs)
