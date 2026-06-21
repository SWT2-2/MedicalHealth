# Full Flow Acceptance Baseline

- updatedAt: 2026-06-19
- gateway: http://127.0.0.1:8080
- source script: `scripts/full_flow_acceptance.sh`
- evidence mode: baseline/offline material

Run strict live full-flow acceptance with:

```bash
MODE=live ./scripts/full_flow_acceptance.sh
```

Run offline material generation with:

```bash
MODE=offline ./scripts/full_flow_acceptance.sh
```

## Service Health Coverage

| Service | Health URL |
|---------|------------|
| api-gateway | `http://127.0.0.1:8080/actuator/health` |
| auth-service | `http://127.0.0.1:8101/actuator/health` |
| catalog-service | `http://127.0.0.1:8102/actuator/health` |
| patient-service | `http://127.0.0.1:8103/actuator/health` |
| registration-service | `http://127.0.0.1:8104/actuator/health` |
| outpatient-service | `http://127.0.0.1:8105/actuator/health` |
| medical-tech-service | `http://127.0.0.1:8106/actuator/health` |
| treatment-service | `http://127.0.0.1:8107/actuator/health` |
| prescription-service | `http://127.0.0.1:8108/actuator/health` |
| billing-service | `http://127.0.0.1:8109/actuator/health` |
| pharmacy-service | `http://127.0.0.1:8110/actuator/health` |
| medical-record-service | `http://127.0.0.1:8111/actuator/health` |
| ai-service | `http://127.0.0.1:8112/actuator/health` |
| notification-service | `http://127.0.0.1:8113/actuator/health` |
| ops-service | `http://127.0.0.1:8114/actuator/health` |

## End-to-End Scenario

| Phase | Coverage | Live evidence source |
|-------|----------|----------------------|
| 1 Patient | Register/login, profile, pre-consultation, triage | P0 token/session/triage assertions |
| 2 Registration | Schedule selection, charge bill, payment, queue | P0 registration, bill, payment, and ticket assertions |
| 3 Doctor | Queue accept, initial consultation, diagnosis, orders | P0 visit-case and order assertions |
| 4 Medical Tech | Typed task lookup, sample collection, lifecycle, AI preliminary report, final result | P0 generated-task assertions |
| 5 Treatment | Typed task lookup, lifecycle, execution record, correction/manual-review boundary | P0 generated-task and execution assertions |
| 6 Billing | Payments, refund boundary, invoice, settlement | P0 payments plus exception/governance evidence |
| 7 Prescription/Pharmacy | AI review, confirm, pay, prepare, dispense, return boundary | P0 prescription and dispense assertions |
| 8 Medical Record | AI draft, formal save, readiness check, archive | P0 medical-record/archive assertions |
| 9 Notification/AI/Ops | WebSocket, pull fallback, AI SSE, RAG, outbox/inbox/dead letters | P0 probes plus exception script |

## Static Deployment Checks

| Check | Expected |
|-------|----------|
| Generated output tracking | No `target/`, `dist/`, `build/`, `node_modules/`, `.class`, `.jar`, `.war`, or `.log` files are tracked |
| Flyway version uniqueness | Unique migration versions per service before strict clean deployment |
| Current known issue | `notification-service` has two `V1_3_0__*.sql` files and should be fixed before relying on Flyway validation |

## Result Semantics

`scripts/full_flow_acceptance.sh` does not downgrade failed live runs to pass. If gateway or P0 live assertions fail, the result is `LIVE_E2E_ASSERTION_FAIL`.
