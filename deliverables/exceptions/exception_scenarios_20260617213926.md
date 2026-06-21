# Exception Scenario Baseline

- updatedAt: 2026-06-19
- gateway: http://127.0.0.1:8080
- source script: `scripts/exception_scenarios.sh`
- evidence mode: baseline/offline material

Run executable strict-live probes with:

```bash
./scripts/exception_scenarios.sh
```

## Executable Scenarios

| Scenario | Reproduce | Expected observation |
|----------|-----------|----------------------|
| Generated output tracking | `git ls-files` generated-output scan | No generated output is tracked |
| Flyway version uniqueness | Migration version scan | Warn when duplicate versions exist; current known duplicate is `notification-service` `V1_3_0` |
| Gateway health | `GET /actuator/health` | `2xx` or `3xx`; HTTP `000` fails strict-live |
| Unauthorized API access | `GET /api/auth/me` without Bearer token | `401` or `403` |
| Missing AI stream session | `GET /api/ai/stream-sessions/not-exist/events` | Controlled `4xx` or `5xx` boundary |
| Unauthorized AI write | `POST /api/ai/stream-sessions` without auth/session setup | `401`, `403`, `400`, or `422` |
| Archive blocking check | `POST /api/case-archives/check?visitCaseId=0` | Controlled success/failure response, not uncontrolled crash |
| Notification pull without token | `GET /api/notifications/pull` | `401` or `403` |
| Ops dead-letter without token | `GET /api/ops/events/dead-letters` | `401` or `403` |

## Business Scenarios Requiring P0 IDs

| Scenario | Expected behavior |
|----------|-------------------|
| Duplicate payment request | Idempotency prevents duplicate payment facts |
| Registration refund | Billing records refund state and downstream services apply terminal events explicitly |
| Prescription without AI review | Confirmation is rejected until latest matching `READY_FOR_CONFIRM` review exists |
| Prescription high-risk override | Manual override reason is required and persisted |
| Pharmacy return before dispense | Return is rejected unless dispense state permits it |
| Archive before closure | Readiness check returns blocking items |
| Medical-tech AI degraded path | AI warning/degraded metadata is saved and final result remains human controlled |
| Treatment correction/manual review | Execution correction is audited and manual-review resolution is explicit |
| WebSocket disconnect | Client can reconnect and use `/api/notifications/pull` cursor fallback |
| RAG miss | AI response contains warning/no-hit metadata without failing business state |
| Ops replay/skip unauthorized | Unauthorized caller is rejected; authorized command is audited and idempotent |

## Result Semantics

| Marker | Meaning |
|--------|---------|
| `STRICT_LIVE_EXCEPTION_PASS` | All executable exception probes matched expected boundaries |
| `STRICT_LIVE_EXCEPTION_FAIL` | At least one executable probe did not match |
| `STRICT_LIVE_FAIL` | Gateway unavailable; no downgrade to offline material |
