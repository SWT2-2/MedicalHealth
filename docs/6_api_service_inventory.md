# API and Service Inventory

## Service Matrix

| Service | Port | Gateway path | Responsibility |
|---------|------|--------------|----------------|
| api-gateway | 8080 | entry point | Routing, JWT pre-check, OpenAPI aggregation, SSE and WebSocket proxying |
| auth-service | 8101 | `/api/auth/**` | Staff login, refresh/logout, role switching, token-version validation, role/permission mutation |
| catalog-service | 8102 | `/api/catalog/**`, `/api/doctor/**` | Departments, staff, doctors, schedules, catalog items, prescription templates, AI schedule drafts |
| patient-service | 8103 | `/api/patient/**`, `/api/triage/**` | Patient profile, patient login, pre-consultation, AI triage, registration/visit binding |
| registration-service | 8104 | `/api/registrations/**`, `/api/registration/**` | Registration, registration payment state, queue ticket lifecycle, compensation retry |
| outpatient-service | 8105 | `/api/outpatient/**` | Visit case, initial consultation, diagnosis, AI suggestions, medical order confirmation |
| medical-tech-service | 8106 | `/api/medical-tech/**` | Exam/lab task execution, AI preliminary report, image analysis, final result |
| treatment-service | 8107 | `/api/treatment/**` | Treatment task execution, execution records, correction, manual-review resolution |
| prescription-service | 8108 | `/api/prescriptions/**`, `/api/prescription/**` | Prescription draft, AI review, confirmation, withdrawal, payment/refund read model |
| billing-service | 8109 | `/api/billing/**` | Charge bills, payments, refunds, invoices, settlements |
| pharmacy-service | 8110 | `/api/pharmacy/**` | Dispense queue, prepare/dispense, pharmacy return |
| medical-record-service | 8111 | `/api/medical-records/**`, `/api/medical-record/**`, `/api/case-archives/**` | AI draft, formal record, archive readiness and archive |
| ai-service | 8112 | `/api/ai/**` | AI scenes, stream sessions, prompt templates, knowledge documents, embeddings, vector indexes, RAG query |
| notification-service | 8113 | `/api/notifications/**`, `/ws/notifications` | Notification list/pull/read, cursor, WebSocket delivery |
| ops-service | 8114 | `/api/ops/**` | Event target aggregation, outbox/inbox/dead-letter query, replay/skip audit |

Gateway public paths are limited to health, OpenAPI assets, staff login/refresh, and patient login/register. Other public gateway routes require a Bearer token.

## Public API Groups

### Authentication

| Method | Path | Purpose |
|--------|------|---------|
| POST | `/api/auth/login` | Staff login with active role |
| POST | `/api/auth/switch-role` | Switch active role for authenticated account |
| POST | `/api/auth/refresh` | Refresh staff token |
| POST | `/api/auth/logout` | Revoke current session |
| GET | `/api/auth/me` | Current staff account and active role |
| GET | `/api/auth/permissions` | Current permission set |

### Catalog

| Method | Path | Purpose |
|--------|------|---------|
| GET/POST/PUT | `/api/catalog/departments`, `/api/catalog/departments/{id}` | Department query and maintenance |
| GET | `/api/catalog/doctors`, `/api/catalog/doctors/{id}` | Doctor summaries and detail |
| GET | `/api/doctor/list`, `/api/doctor/detail` | Frontend-compatible doctor endpoints |
| GET/POST/PUT | `/api/catalog/staff`, `/api/catalog/staff/{id}` | Staff query and maintenance |
| POST | `/api/catalog/staff/{id}/disable` | Disable staff |
| POST/PUT | `/api/catalog/staff/doctors`, `/api/catalog/staff/doctors/{doctorProfileId}` | Doctor profile maintenance |
| GET/POST/PUT | `/api/catalog/schedules/available`, `/api/catalog/schedules`, `/api/catalog/schedules/{id}` | Schedule lookup and maintenance |
| GET | `/api/catalog/medicines`, `/api/catalog/medical-items` | Medicine and medical item catalogs |
| GET | `/api/catalog/prescription-templates`, `/api/catalog/prescription-templates/{id}` | Prescription templates |
| POST/GET | `/api/catalog/schedule-suggestions` | AI schedule draft create/list |
| GET/POST | `/api/catalog/schedule-suggestions/{draftId}`, `/api/catalog/schedule-suggestions/{draftId}/apply` | Schedule draft detail/apply |

### Patient and Triage

| Method | Path | Purpose |
|--------|------|---------|
| POST | `/api/patient/register` | Create patient profile |
| POST | `/api/patient/login` | Patient login through patient BFF |
| GET | `/api/patient/info` | Current patient summary |
| GET/PUT | `/api/patient/profile` | Patient profile detail/update |
| POST/GET | `/api/patient/pre-consultations`, `/api/patient/pre-consultations/{sessionId}` | Pre-consultation session |
| POST | `/api/patient/pre-consultations/{sessionId}/messages` | Append patient/AI/system message |
| POST | `/api/patient/pre-consultations/{sessionId}/triage` | AI triage for a session |
| POST | `/api/triage/consult` | Compatible triage endpoint |

### Registration and Queue

| Method | Path | Purpose |
|--------|------|---------|
| POST/GET | `/api/registrations`, `/api/registrations/{registrationId}/cancel` | Canonical registration create/list/cancel |
| POST/GET | `/api/registration/create`, `/api/registration/list`, `/api/registration/cancel` | Frontend-compatible registration endpoints |
| GET | `/api/registrations/queue` | Queue tickets |
| POST | `/api/registrations/queue/call-next` | Call next waiting patient |
| POST | `/api/registrations/queue/{ticketId}/call` | Call specified ticket |
| POST | `/api/registrations/queue/{ticketId}/skip` | Skip ticket |
| POST | `/api/registrations/queue/{ticketId}/recall` | Recall skipped/called ticket |
| POST | `/api/registrations/queue/{ticketId}/accept` | Start consultation |
| POST | `/api/registrations/queue/{ticketId}/complete` | Complete queue ticket |

### Outpatient

| Method | Path | Purpose |
|--------|------|---------|
| GET | `/api/outpatient/visit-cases/{visitCaseId}` | Visit case detail |
| GET | `/api/outpatient/visit-cases/by-registration` | Visit case by registration |
| GET | `/api/outpatient/visit-overviews/mine` | Patient visit overview |
| GET | `/api/outpatient/doctor/visit-overviews` | Doctor visit queue/overview |
| PUT | `/api/outpatient/visit-cases/{visitCaseId}/initial-consultation` | Save initial consultation |
| POST | `/api/outpatient/visit-cases/{visitCaseId}/diagnoses` | Save diagnosis |
| POST | `/api/outpatient/visit-cases/{visitCaseId}/ai-suggestions` | Create AI suggestion draft |
| POST | `/api/outpatient/visit-cases/{visitCaseId}/medical-orders/confirm` | Confirm exam/lab/treatment/prescription order |

### Medical Tech and Treatment

| Method | Path | Purpose |
|--------|------|---------|
| GET | `/api/medical-tech/tasks`, `/api/medical-tech/tasks/mine`, `/api/medical-tech/tasks/{taskId}` | Medical-tech task lookup |
| POST | `/api/medical-tech/tasks/{taskId}/sample-collect` | Sample collection |
| POST | `/api/medical-tech/tasks/{taskId}/accept`, `/start`, `/complete` | Task execution lifecycle |
| POST | `/api/medical-tech/tasks/{taskId}/ai-preliminary-reports` | Manually create AI preliminary report |
| POST | `/api/medical-tech/tasks/{taskId}/ai-preliminary-reports/generate` | Request AI preliminary report |
| POST | `/api/medical-tech/tasks/{taskId}/image-analysis` | Request image analysis |
| POST | `/api/medical-tech/ai-preliminary-reports/{reportId}/review` | Review AI report |
| POST | `/api/medical-tech/tasks/{taskId}/final-result` | Confirm final result |
| GET | `/api/treatment/tasks`, `/api/treatment/tasks/mine`, `/api/treatment/tasks/{taskId}` | Treatment task lookup |
| POST | `/api/treatment/tasks/{taskId}/accept`, `/start`, `/complete` | Treatment lifecycle |
| GET/POST | `/api/treatment/tasks/{taskId}/execution-records` | Execution record list/create |
| POST | `/api/treatment/execution-records/{recordId}/correct` | Correct execution record |
| GET/POST | `/api/treatment/tasks/{taskId}/manual-reviews`, `/manual-reviews/resolve` | Manual-review list/resolve |

### Prescription, Billing, Pharmacy, Record

| Method | Path | Purpose |
|--------|------|---------|
| POST | `/api/prescriptions`, `/api/prescription/create` | Create prescription draft |
| GET | `/api/prescriptions/{prescriptionId}` | Prescription detail |
| GET | `/api/prescriptions/mine`, `/api/prescription/list` | Prescription list |
| POST | `/api/prescriptions/{prescriptionId}/ai-review`, `/api/prescription/check` | AI prescription review |
| POST | `/api/prescriptions/{prescriptionId}/confirm` | Confirm with AI-review binding |
| POST | `/api/prescriptions/{prescriptionId}/withdraw` | Withdraw prescription |
| GET/POST | `/api/billing/charge-bills`, `/api/billing/charge-bills/{chargeBillId}/pay` | Bill list/detail/payment |
| POST/GET | `/api/billing/charge-bills/{chargeBillId}/refunds` | Refund apply/list |
| POST | `/api/billing/refunds/{refundId}/approve`, `/reject`, `/manual-close` | Refund processing |
| POST/GET | `/api/billing/charge-bills/{chargeBillId}/invoices` | Invoice issue/list |
| POST | `/api/billing/invoices/{invoiceId}/reprint` | Invoice reprint |
| POST/GET | `/api/billing/settlements`, `/api/billing/settlements/{settlementId}` | Settlement create/detail |
| POST | `/api/billing/settlements/{settlementId}/confirm`, `/adjustments/confirm`, `/export` | Settlement closeout |
| GET | `/api/pharmacy/dispense-orders`, `/api/pharmacy/queue`, `/api/pharmacy/dispense-orders/{orderId}`, `/api/pharmacy/dispense-orders/mine` | Dispense order lookup |
| POST | `/api/pharmacy/dispense-orders/{orderId}/prepare`, `/dispense` | Prepare and dispense |
| POST/GET | `/api/pharmacy/dispense-orders/{orderId}/returns` | Request/list return |
| POST | `/api/pharmacy/returns/{returnId}/complete` | Complete return |
| POST | `/api/medical-records/drafts/generate`, `/api/medical-record/generate` | Generate AI medical-record draft |
| POST/GET | `/api/medical-records`, `/api/medical-record/save`, `/api/medical-record/list` | Save/list formal records |
| GET | `/api/medical-records/{recordId}`, `/api/medical-record/detail` | Record detail |
| POST | `/api/case-archives/check`, `/api/case-archives/archive` | Archive readiness check and archive |

### AI, Notification, Ops

| Method | Path | Purpose |
|--------|------|---------|
| POST/GET | `/api/ai/scenes/invoke`, `/api/ai/records/{recordId}` | AI scene invocation and record detail |
| GET | `/api/ai/prompt-templates` | Prompt template list |
| POST/GET | `/api/ai/stream-sessions`, `/api/ai/stream-sessions/{sessionNo}` | AI stream session create/status |
| POST | `/api/ai/stream-sessions/{sessionNo}/chunks` | Append stream chunk |
| GET | `/api/ai/stream-sessions/{sessionNo}/events` | AI SSE stream |
| POST/GET/PUT | `/api/ai/knowledge/documents`, `/documents/{id}`, `/documents/{id}/enabled` | Knowledge document lifecycle |
| GET/POST | `/api/ai/knowledge/documents/{id}/chunks`, `/documents/{id}/embedding-jobs` | Chunks and embedding jobs |
| POST/GET | `/api/ai/knowledge/embedding-jobs/{jobNo}/execute`, `/embedding-jobs/{jobNo}` | Embedding execution/status |
| GET/POST/PUT | `/api/ai/knowledge/vector-indexes`, `/vector-indexes/{version}/activate`, `/vector-indexes/{version}/enabled` | Vector index metadata |
| POST | `/api/ai/knowledge/rag/query` | RAG query |
| GET/PATCH | `/api/notifications`, `/api/notifications/pull`, `/api/notifications/read` | Notification list, cursor pull, mark read |
| WS | `/ws/notifications` | Notification WebSocket |
| GET | `/api/ops/targets` | Aggregated target services |
| GET | `/api/ops/events/outbox`, `/inbox`, `/dead-letters` | Event operations query |
| POST | `/api/ops/events/{stream}/{eventId}/replay`, `/skip` | Replay/skip event operations |

## Internal Service APIs

Internal APIs are protected by the service-token guard and are not routed through the public gateway in normal use.

| Service | Internal path group | Purpose |
|---------|---------------------|---------|
| auth | `/api/internal/auth/**`, `/api/auth/internal/patient/login` | Role binding, account disable, permission mutation, token-version validation, patient BFF login |
| catalog | `/api/internal/catalog/schedules/**` | Schedule reserve preview and reserve |
| patient | `/api/internal/patient/pre-consultations/**` | Bind pre-consultation to registration/visit and expose doctor summaries |
| registration | `/api/internal/registration/**` | Apply payment success and retry compensation |
| outpatient | `/api/internal/outpatient/registration-paid-events` | Create visit case from paid registration |
| billing | `/api/internal/billing/**` | Create/pay/cancel bills and process refunds for services |
| medical-tech/treatment/prescription/pharmacy | `/api/internal/*/payment-succeeded-events`, `/refund-terminal-events` | Apply payment and refund terminal events |
| medical-record | `/api/internal/medical-record/**` | Apply AI final, AI stream completion, archive readiness |
| ai | `/api/internal/ai/**`, `/api/internal/ai/knowledge/**` | Service-token AI invocation and knowledge operations |
| notification | `/api/internal/notifications/**` | Publish notification-requested events |
| ops/event-enabled services | `/api/internal/*/ops/{stream}` | Per-service event list/replay/skip |

## Acceptance Coverage

| Script | Coverage |
|--------|----------|
| `scripts/p0_acceptance.sh` | Login, patient triage, registration/payment, queue, outpatient, downstream orders, prescription/pharmacy, medical record, notification, AI stream |
| `scripts/full_flow_acceptance.sh` | Health probes for ports `8080`, `8101-8114`, then strict live P0 orchestration |
| `scripts/exception_scenarios.sh` | Unauthorized access, invalid AI stream, archive check, notification pull, ops dead-letter boundary |
| `scripts/demo_story.sh` | Demo role sequence and evidence checklist |
