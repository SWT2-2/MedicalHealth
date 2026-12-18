"""Read-only Traditional Chinese Medicine RAG sidecar.

The package exposes a single ASGI application in :mod:`app.main`. The corpus under
``ai-rag-sidecar/data`` is immutable input; everything in this package is derived at runtime.
"""

__all__ = ["main"]
