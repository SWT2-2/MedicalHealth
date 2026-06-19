# Defense Materials

## Project Positioning

The project is a smart outpatient platform built as 14 domain/platform services plus one Spring Cloud Gateway and one Vue 3 frontend. It covers patient self-service, triage, registration, doctor workstation, medical-tech execution, treatment, prescription, pharmacy, cashier, medical records, AI assistance, notifications, and operations governance.

## Architecture Highlights

- Gateway centralizes HTTP routing, JWT pre-check, token-version validation calls, CORS, OpenAPI aggregation, AI SSE proxying, and notification WebSocket proxying.
- Each service owns its schema. Business writes do not cross service database boundaries.
- Outbox/Inbox, idempotency records, and operation audits give replayable integration boundaries for payment, registration, order generation, prescription, pharmacy, archive readiness, refund terminal handling, AI, notification, and ops flows.
- Billing is the payment/refund/invoice/settlement source of truth; downstream services maintain read models or task state only for their domain.
- AI service centralizes scene invocation, prompt templates, stream sessions, knowledge documents, chunking, embedding jobs, vector-index metadata, and RAG query.
- Frontend keeps real API paths and supports mock fallback for defense when a full local stack cannot be started.

## Latest Delivery Scope

| Area | Current capability |
|------|--------------------|
| Auth/Gateway | Staff login, role switch, refresh/logout, current user/permission lookup, internal token-version validation |
| Catalog | Departments, staff, doctors, schedules, medicines, medical items, prescription templates, AI schedule suggestions |
| Patient | Patient register/login, profile, pre-consultation sessions, messages, AI triage, registration/visit binding |
| Registration | Schedule-based registration, charge bill binding, payment success, queue ticket call/skip/recall/accept/complete, compensation retry |
| Outpatient | Visit case lookup, initial consultation, diagnosis, AI suggestions, medical order confirmation |
| Billing | Multi-business charge bills, idempotent payment, refunds, manual close, invoices, reprint, settlement generation/confirm/adjust/export |
| Medical tech | Exam/lab tasks, sample collection, execution lifecycle, AI preliminary report, image analysis, AI review, final result |
| Treatment | Treatment tasks, execution records, correction, manual review resolution, refund terminal handling |
| Prescription | Drafts, AI review version binding, confirmation, withdrawal, high-risk manual override, payment/refund read model |
| Pharmacy | Paid-prescription dispense queue, prepare, dispense, return request, return completion |
| Medical record | AI draft, formal record save/list/detail, archive readiness check, archive |
| AI/RAG | Prompt templates, AI scenes, stream sessions/SSE, knowledge import, chunks, embedding jobs, vector metadata, RAG query |
| Notification/Ops | Notification pull/read/WebSocket, event source contract, ops target aggregation, outbox/inbox/dead-letter query, replay/skip audit |

## Core Business Demonstration

1. Patient logs in, creates a pre-consultation, appends symptoms, and receives AI triage.
2. Patient selects an available schedule, creates registration, pays the registration bill, and enters the queue.
3. Doctor calls and accepts the patient, saves initial consultation and diagnosis, requests AI suggestions, and confirms orders.
4. Billing creates charge bills for downstream work and records payments.
5. Medical-tech and treatment teams execute generated tasks; medical-tech can generate and review AI preliminary reports before final result.
6. Doctor creates a prescription, runs AI review, confirms the latest safe review version, and the patient pays.
7. Pharmacy prepares and dispenses the paid prescription; refund/return boundaries are available for exception handling.
8. Doctor generates an AI medical-record draft, saves the formal record, runs archive readiness checks, and archives the case.
9. Notification, AI streaming, RAG, and ops pages show realtime and governance boundaries.

## Data Consistency Points

- Payment state is centralized in `billing-service`; other services consume payment success or refund terminal events.
- Registration payment success creates the queue and enables outpatient visit creation.
- Outpatient owns confirmed medical orders and triggers downstream work creation through billing/payment paths.
- Prescription confirmation is guarded by AI-review version binding and supports explicit manual override for high-risk cases.
- Pharmacy work starts only from paid prescription events.
- Medical record archive is blocked until payment, refund, medical-tech, treatment, pharmacy, and formal-record prerequisites are satisfied.
- Ops commands are audited and idempotent; replay/skip does not silently mutate domain facts without a target service boundary.

## AI Capabilities

- Pre-consultation chat and triage.
- Diagnostic and order suggestions.
- Prescription AI review.
- Medical-record draft generation.
- Exam/lab preliminary report and image analysis.
- AI schedule suggestions.
- Prompt-template inventory.
- Knowledge document import, chunking, embedding jobs, vector-index activation, and RAG query.
- Deterministic degraded behavior for acceptance when external model providers are unavailable.

## Evidence Package

| Evidence | Source |
|----------|--------|
| Requirements, design, technical design | `docs/1_requirements.md`, `docs/2_design.md`, `docs/3_technical_design.md` |
| Deployment and database design | `docs/4_deployment.md`, `docs/5_database_design.md` |
| API and service inventory | `docs/6_api_service_inventory.md` |
| Exception scenarios | `docs/8_exception_scenarios.md`, `scripts/exception_scenarios.sh` |
| P0 acceptance | `scripts/p0_acceptance.sh`, `deliverables/acceptance/` |
| Full-flow acceptance | `scripts/full_flow_acceptance.sh`, `deliverables/acceptance/` |
| Demo storyboard | `scripts/demo_story.sh`, `deliverables/demo/` |
| Frontend build/test | `frontend/package.json` scripts `build` and `test` |
| Backend test boundary | Maven tests under `backend-services/*/src/test` |

## Defense Risks and Boundaries

- Full Compose startup is resource-heavy because every backend image builds from source.
- External payment, SMS, and model-provider integrations are intentionally mocked or simulated.
- RAG uses deterministic repository-backed behavior and vector-index metadata; Redis is included as an extension boundary.
- Live acceptance is strict and should not be reported as pass when the gateway or generated IDs/tasks are missing.
- `notification-service` currently contains two Flyway migration files with version `V1_3_0`; a clean strict database deployment should resolve that version collision before relying on Flyway validation.
