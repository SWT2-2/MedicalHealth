# Staged Acceptance Transcript

- generatedAt: 20260619190425
- stage: record-ai-clinical-prereq
- gateway: http://172.19.0.5:8080
- strictLive: 1
- curlTimeoutSeconds: 25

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
- pre consultation create: captured sessionId=23
| pre consultation message | `/api/patient/pre-consultations/{id}/messages` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation triage | `/api/patient/pre-consultations/{id}/triage` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule lookup | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule lookup: captured scheduleId=1
| registration create | `/api/registration/create` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration create: captured registrationId=20
- registration create: captured chargeBillId=37
| registration payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| registration paid status | `/api/registration/list` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration paid status: captured queueTicketId=18
| queue call next | `/api/registrations/queue/call-next` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- queue call next: captured queueTicketId=17
| queue accept | `/api/registrations/queue/{ticketId}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| visit case lookup | `/api/outpatient/visit-cases/by-registration` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- visit case lookup: captured visitCaseId=18
| doctor initial consultation | `/api/outpatient/visit-cases/{id}/initial-consultation` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| doctor diagnosis | `/api/outpatient/visit-cases/{id}/diagnoses` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite examination order | `/api/outpatient/visit-cases/{id}/medical-orders/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- archive prerequisite examination order: captured chargeBillId=38
| archive prerequisite examination payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite medical tech task lookup | `/api/medical-tech/tasks?taskType=EXAMINATION` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:04:47.968+00:00","path":"/api/medical-tech/tasks","status":500,"error":"Internal Server Error","requestId":"623f779e-68"} |
- archive prerequisite medical tech task lookup: missing required medicalTaskIdForChargeBill
| archive prerequisite treatment order | `/api/outpatient/visit-cases/{id}/medical-orders/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- archive prerequisite treatment order: captured chargeBillId=39
| archive prerequisite treatment payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite treatment task lookup | `/api/treatment/tasks?taskType=TREATMENT` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:05:09.442+00:00","path":"/api/treatment/tasks","status":500,"error":"Internal Server Error","requestId":"221d886e-80"} |
- archive prerequisite treatment task lookup: missing required treatmentTaskIdForChargeBill
- record-ai state: saved /root/work/deliverables/acceptance/staged_record_ai_state.env

## Result

LIVE_STAGE_ASSERTION_FAIL: 4 required live assertion(s) failed.
