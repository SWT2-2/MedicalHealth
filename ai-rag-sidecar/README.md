# ai-rag-sidecar

Read-only retrieval sidecar over the Pharmacopoeia 2025 corpus (613 herbs / 7,408 sections).
It is deliberately separate from `ai-langchain-sidecar:8120`: this service only returns
citable Pharmacopoeia text, while the LangGraph sidecar owns prescription orchestration.

## Endpoints

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/health` | Corpus counters (`613`/`7408`) and retrieval mode. |
| `POST` | `/v1/rag/search` | BM25 section search (`query`, `sections?`, `topK`, `herbFilter?`). |
| `POST` | `/v1/rag/herb-sections` | Exact monograph / processed-variant / section lookup. |
| `POST` | `/v1/rag/compatibility-evidence` | Deduplicated 注意/禁忌 evidence per herb pair. |
| `POST` | `/v1/rag/verify-citations` | Recall-scoped `chunk_id` verification. |

`citationId` is the corpus `chunk_id` (`section-0048-008`); the Java service stores it verbatim
and later calls `verify-citations` so a model-invented id is rejected instead of trusted.

## Retrieval and degradation

* Default startup is pure-Python BM25 with dictionary-assisted bigram tokenisation. No model,
  network or PyTorch import is needed, so the container boots in seconds.
* When `RAG_BGE_MODEL_PATH` points at a non-empty local directory **and**
  `sentence-transformers` is installed, the sidecar encodes sections once at boot and reports
  `HYBRID_RRF` (BM25 + BGE reciprocal-rank fusion).
* A missing model directory, an empty directory, a missing `sentence-transformers` install or a
  model load error all log a warning and stay on `BM25_ONLY`; the service never fails to start
  because of an optional model.

## Configuration

| Variable | Default | Meaning |
| --- | --- | --- |
| `RAG_DATA_DIR` | `<repo>/ai-rag-sidecar/data` | Read-only corpus and mapping root. |
| `RAG_BGE_MODEL_PATH` | unset | Local BGE model directory for hybrid retrieval. |

In `docker-compose.yml` the service only receives `RAG_BGE_MODEL_PATH` as an environment variable
(there is no host volume for the model in the current compose file), and the runtime image installs
`requirements.txt` only, which excludes `sentence-transformers`. Hybrid retrieval inside a container
therefore needs a custom image that adds `sentence-transformers` and the model directory; otherwise
the sidecar logs a warning and stays on `BM25_ONLY`.

## Run

```bash
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements-dev.txt
uvicorn app.main:app --host 127.0.0.1 --port 8121
```

Hybrid retrieval is opt-in: install `sentence-transformers` in the same environment and point
`RAG_BGE_MODEL_PATH` at a local model directory (for example `BAAI/bge-small-zh-v1.5` downloaded
ahead of time). The service encodes the sections once at boot and reports `HYBRID_RRF`.

## Tests

The suite is fully offline and uses FastAPI's `TestClient`:

```bash
python3 -m pytest -v ai-rag-sidecar/tests
```

Current baseline: **42 passed**. It covers the health counters, mixed retrieval, exact section/variant lookup, compatibility
deduplication and citation verification, plus blank/unknown inputs that must return 4xx or a safe
empty result rather than a 500.
