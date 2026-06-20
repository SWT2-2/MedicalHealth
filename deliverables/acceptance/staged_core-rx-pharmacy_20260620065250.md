# Staged Acceptance Transcript

- generatedAt: 20260620065250
- stage: core-rx-pharmacy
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
- pre consultation create: captured sessionId=36
| pre consultation message | `/api/patient/pre-consultations/{id}/messages` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation triage | `/api/patient/pre-consultations/{id}/triage` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule create for doctor | `/api/catalog/schedules` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule lookup: captured scheduleId=23
| registration create | `/api/registration/create` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration create: captured registrationId=33
- registration create: captured chargeBillId=60
| registration payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| registration paid status | `/api/registration/list` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration paid status: captured queueTicketId=29
| queue call next | `/api/registrations/queue/call-next` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- queue call next: captured queueTicketId=29
| queue accept | `/api/registrations/queue/{ticketId}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| visit case lookup | `/api/outpatient/visit-cases/by-registration` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- visit case lookup: captured visitCaseId=24
| doctor initial consultation | `/api/outpatient/visit-cases/{id}/initial-consultation` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| doctor diagnosis | `/api/outpatient/visit-cases/{id}/diagnoses` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| prescription create | `/api/prescriptions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prescription create: captured prescriptionId=13
| prescription AI review | `/api/prescriptions/{id}/ai-review` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prescription AI review: captured aiReviewId=11
| prescription confirm | `/api/prescriptions/{id}/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prescription confirm: captured chargeBillId=61
| prescription payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pharmacy order lookup | `/api/pharmacy/dispense-orders` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS attempt=1 |
- pharmacy order lookup: captured dispenseOrderIdForPrescription=6
| pharmacy prepare | `/api/pharmacy/dispense-orders/{id}/prepare` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pharmacy dispense | `/api/pharmacy/dispense-orders/{id}/dispense` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |

## Result

LIVE_STAGE_ASSERTION_PASS: all core-rx-pharmacy steps returned successful business assertions.
