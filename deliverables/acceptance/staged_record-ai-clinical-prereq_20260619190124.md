# Staged Acceptance Transcript

- generatedAt: 20260619190124
- stage: record-ai-clinical-prereq
- gateway: http://172.19.0.5:8080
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
- pre consultation create: captured sessionId=22
| pre consultation message | `/api/patient/pre-consultations/{id}/messages` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation triage | `/api/patient/pre-consultations/{id}/triage` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule lookup | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule lookup: captured scheduleId=1
| registration create | `/api/registration/create` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration create: captured registrationId=19
- registration create: captured chargeBillId=33
| registration payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| registration paid status | `/api/registration/list` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration paid status: captured queueTicketId=17
| queue call next | `/api/registrations/queue/call-next` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- queue call next: captured queueTicketId=16
| queue accept | `/api/registrations/queue/{ticketId}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| visit case lookup | `/api/outpatient/visit-cases/by-registration` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- visit case lookup: captured visitCaseId=17
| doctor initial consultation | `/api/outpatient/visit-cases/{id}/initial-consultation` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| doctor diagnosis | `/api/outpatient/visit-cases/{id}/diagnoses` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite examination order | `/api/outpatient/visit-cases/{id}/medical-orders/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- archive prerequisite examination order: captured chargeBillId=34
| archive prerequisite examination payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite medical tech task lookup | `/api/medical-tech/tasks?taskType=EXAMINATION` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS attempt=1 |
- archive prerequisite medical tech task lookup: captured medicalTaskIdForChargeBill=6
| archive prerequisite medical tech accept | `/api/medical-tech/tasks/{id}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite medical tech start | `/api/medical-tech/tasks/{id}/start` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite medical tech complete | `/api/medical-tech/tasks/{id}/complete` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite medical tech final result | `/api/medical-tech/tasks/{id}/final-result` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite treatment order | `/api/outpatient/visit-cases/{id}/medical-orders/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- archive prerequisite treatment order: captured chargeBillId=35
| archive prerequisite treatment payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite treatment task lookup | `/api/treatment/tasks?taskType=TREATMENT` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS attempt=1 |
- archive prerequisite treatment task lookup: captured treatmentTaskIdForChargeBill=5
| archive prerequisite treatment accept | `/api/treatment/tasks/{id}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite treatment start | `/api/treatment/tasks/{id}/start` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite treatment execution record | `/api/treatment/tasks/{id}/execution-records` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite treatment complete | `/api/treatment/tasks/{id}/complete` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- record-ai state: saved /root/work/deliverables/acceptance/staged_record_ai_state.env

## Result

LIVE_STAGE_ASSERTION_PASS: all record-ai-clinical-prereq steps returned successful business assertions.
