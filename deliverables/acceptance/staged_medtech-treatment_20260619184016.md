# Staged Acceptance Transcript

- generatedAt: 20260619184016
- stage: medtech-treatment
- gateway: http://172.19.0.7:8080
- strictLive: 1
- curlTimeoutSeconds: 20

| Step | Endpoint | Result |
|------|----------|--------|
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| patient registration | `/api/patient/register` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- patient registration: captured accountBindingStatus=UNBOUND
| patient login | `/api/patient/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- patient login: captured accessToken=<redacted-token>
- patient login: captured patientId=1
| doctor login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- doctor login: captured accessToken=<redacted-token>
| admin login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- admin login: captured accessToken=<redacted-token>
| pre consultation create | `/api/patient/pre-consultations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- pre consultation create: captured sessionId=19
| pre consultation message | `/api/patient/pre-consultations/{id}/messages` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation triage | `/api/patient/pre-consultations/{id}/triage` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule lookup | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule lookup: captured scheduleId=1
| registration create | `/api/registration/create` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration create: captured registrationId=16
- registration create: captured chargeBillId=26
| registration payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| registration paid status | `/api/registration/list` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration paid status: captured queueTicketId=14
| queue call next | `/api/registrations/queue/call-next` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- queue call next: captured queueTicketId=13
| queue accept | `/api/registrations/queue/{ticketId}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| visit case lookup | `/api/outpatient/visit-cases/by-registration` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- visit case lookup: captured visitCaseId=14
| doctor initial consultation | `/api/outpatient/visit-cases/{id}/initial-consultation` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| doctor diagnosis | `/api/outpatient/visit-cases/{id}/diagnoses` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical order examination | `/api/outpatient/visit-cases/{id}/medical-orders/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical order examination: captured chargeBillId=27
| medical order examination payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical order treatment | `/api/outpatient/visit-cases/{id}/medical-orders/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical order treatment: captured chargeBillId=28
| medical order treatment payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical tech task lookup | `/api/medical-tech/tasks?taskType=EXAMINATION` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS attempt=1 |
- medical tech task lookup: captured medicalTaskIdForChargeBill=4
| medical tech accept | `/api/medical-tech/tasks/{id}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical tech start | `/api/medical-tech/tasks/{id}/start` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical tech AI preliminary | `/api/medical-tech/tasks/{id}/ai-preliminary-reports/generate` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"518f7a34-3d41-4857-b7d0-37b530fca46a","timestamp":"2026-06-19T18:40:23.353452470Z"} |
| medical tech complete | `/api/medical-tech/tasks/{id}/complete` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical tech final result | `/api/medical-tech/tasks/{id}/final-result` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment task lookup | `/api/treatment/tasks?taskType=TREATMENT` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS attempt=1 |
- treatment task lookup: captured treatmentTaskIdForChargeBill=3
| treatment accept | `/api/treatment/tasks/{id}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment start | `/api/treatment/tasks/{id}/start` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment execution record | `/api/treatment/tasks/{id}/execution-records` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment complete | `/api/treatment/tasks/{id}/complete` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |

## Result

LIVE_STAGE_ASSERTION_FAIL: 1 required live assertion(s) failed.
