# Staged Acceptance Transcript

- generatedAt: 20260619190005
- stage: record-ai-clinical-prereq
- gateway: http://localhost:18080
- strictLive: 1
- curlTimeoutSeconds: 20

| Step | Endpoint | Result |
|------|----------|--------|
| health | `/actuator/health` | LIVE_ASSERT_FAIL HTTP_000 gateway unavailable |
| patient registration | `/api/patient/register` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- patient registration: missing required accountBindingStatus
| patient login | `/api/patient/login` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- patient login: missing required accessToken
- patient login: missing required patientId
| doctor login | `/api/auth/login` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- doctor login: missing required accessToken
| admin login | `/api/auth/login` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- admin login: missing required accessToken
| pre consultation create | `/api/patient/pre-consultations` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- pre consultation create: missing required sessionId
| pre consultation message | `/api/patient/pre-consultations/{id}/messages` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
| pre consultation triage | `/api/patient/pre-consultations/{id}/triage` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
| schedule lookup | `/api/catalog/schedules/available` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- schedule lookup: missing required scheduleId
| registration create | `/api/registration/create` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- registration create: missing required registrationId
- registration create: missing required chargeBillId
| registration payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
| registration paid status | `/api/registration/list` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- registration paid status: missing required queueTicketId
| queue call next | `/api/registrations/queue/call-next` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- queue call next: missing required queueTicketId
| queue accept | `/api/registrations/queue/{ticketId}/accept` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
| visit case lookup | `/api/outpatient/visit-cases/by-registration` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- visit case lookup: missing required visitCaseId
| doctor initial consultation | `/api/outpatient/visit-cases/{id}/initial-consultation` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
| doctor diagnosis | `/api/outpatient/visit-cases/{id}/diagnoses` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
| archive prerequisite examination order | `/api/outpatient/visit-cases/{id}/medical-orders/confirm` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- archive prerequisite examination order: missing required chargeBillId
| archive prerequisite examination payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
| archive prerequisite medical tech task lookup | `/api/medical-tech/tasks?taskType=EXAMINATION` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- archive prerequisite medical tech task lookup: missing required medicalTaskIdForChargeBill
| archive prerequisite treatment order | `/api/outpatient/visit-cases/{id}/medical-orders/confirm` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- archive prerequisite treatment order: missing required chargeBillId
| archive prerequisite treatment payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
| archive prerequisite treatment task lookup | `/api/treatment/tasks?taskType=TREATMENT` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- archive prerequisite treatment task lookup: missing required treatmentTaskIdForChargeBill
- record-ai state: saved /root/work/deliverables/acceptance/staged_record_ai_state.env

## Result

LIVE_STAGE_ASSERTION_FAIL: 39 required live assertion(s) failed.
