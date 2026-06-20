# Staged Acceptance Transcript

- generatedAt: 20260619182518
- stage: core-rx-pharmacy
- gateway: http://172.19.0.8:8080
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
- pre consultation create: captured sessionId=15
| pre consultation message | `/api/patient/pre-consultations/{id}/messages` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation triage | `/api/patient/pre-consultations/{id}/triage` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule lookup | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule lookup: captured scheduleId=1
| registration create | `/api/registration/create` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration create: captured registrationId=13
- registration create: captured chargeBillId=20
| registration payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| registration paid status | `/api/registration/list` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration paid status: captured queueTicketId=11
| queue call next | `/api/registrations/queue/call-next` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- queue call next: captured queueTicketId=10
| queue accept | `/api/registrations/queue/{ticketId}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| visit case lookup | `/api/outpatient/visit-cases/by-registration` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- visit case lookup: captured visitCaseId=11
| doctor initial consultation | `/api/outpatient/visit-cases/{id}/initial-consultation` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| doctor diagnosis | `/api/outpatient/visit-cases/{id}/diagnoses` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| prescription create | `/api/prescriptions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prescription create: captured prescriptionId=6
| prescription AI review | `/api/prescriptions/{id}/ai-review` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prescription AI review: captured aiReviewId=4
| prescription confirm | `/api/prescriptions/{id}/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prescription confirm: captured chargeBillId=21
| prescription payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pharmacy order lookup | `/api/pharmacy/dispense-orders` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS attempt=1 |
- pharmacy order lookup: missing required dispenseOrderIdForPrescription

## Result

LIVE_STAGE_ASSERTION_FAIL: 1 required live assertion(s) failed.
