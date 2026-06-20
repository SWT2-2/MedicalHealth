# Staged Acceptance Transcript

- generatedAt: 20260619183028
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
- pre consultation create: captured sessionId=16
| pre consultation message | `/api/patient/pre-consultations/{id}/messages` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T18:30:30.203+00:00","path":"/api/patient/pre-consultations/16/messages","status":500,"error":"Internal Server Error","requestId":"07b6320a-73"} |
| pre consultation triage | `/api/patient/pre-consultations/{id}/triage` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
| schedule lookup | `/api/catalog/schedules/available` | LIVE_ASSERT_FAIL HTTP_000 code=N/A message=N/A body=N/A |
- schedule lookup: missing required scheduleId
| registration create | `/api/registration/create` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T18:31:24.993+00:00","path":"/api/registration/create","status":500,"error":"Internal Server Error","requestId":"79575ce0-76"} |
- registration create: missing required registrationId
- registration create: missing required chargeBillId
| registration payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T18:31:28.223+00:00","path":"/api/billing/charge-bills//pay","status":500,"error":"Internal Server Error","requestId":"7452d691-77"} |
| registration paid status | `/api/registration/list` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T18:31:31.389+00:00","path":"/api/registration/list","status":500,"error":"Internal Server Error","requestId":"090cd26e-78"} |
- registration paid status: missing required queueTicketId
| queue call next | `/api/registrations/queue/call-next` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T18:31:34.559+00:00","path":"/api/registrations/queue/call-next","status":500,"error":"Internal Server Error","requestId":"1a834c06-79"} |
- queue call next: missing required queueTicketId
| queue accept | `/api/registrations/queue/{ticketId}/accept` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T18:31:37.722+00:00","path":"/api/registrations/queue//accept","status":500,"error":"Internal Server Error","requestId":"2a61e4bc-80"} |
| visit case lookup | `/api/outpatient/visit-cases/by-registration` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T18:31:40.864+00:00","path":"/api/outpatient/visit-cases/by-registration","status":500,"error":"Internal Server Error","requestId":"4036175a-81"} |
- visit case lookup: missing required visitCaseId
| doctor initial consultation | `/api/outpatient/visit-cases/{id}/initial-consultation` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T18:31:44.027+00:00","path":"/api/outpatient/visit-cases//initial-consultation","status":500,"error":"Internal Server Error","requestId":"99d292de-82"} |
| doctor diagnosis | `/api/outpatient/visit-cases/{id}/diagnoses` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T18:31:47.162+00:00","path":"/api/outpatient/visit-cases//diagnoses","status":500,"error":"Internal Server Error","requestId":"b3679573-83"} |
| prescription create | `/api/prescriptions` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T18:31:50.299+00:00","path":"/api/prescriptions","status":500,"error":"Internal Server Error","requestId":"9d026af8-84"} |
- prescription create: missing required prescriptionId
| prescription AI review | `/api/prescriptions/{id}/ai-review` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T18:31:53.466+00:00","path":"/api/prescriptions//ai-review","status":500,"error":"Internal Server Error","requestId":"37a1e6a7-85"} |
- prescription AI review: missing required aiReviewId
| prescription confirm | `/api/prescriptions/{id}/confirm` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T18:31:56.635+00:00","path":"/api/prescriptions//confirm","status":500,"error":"Internal Server Error","requestId":"15b5036d-86"} |
- prescription confirm: missing required chargeBillId
| prescription payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T18:31:59.802+00:00","path":"/api/billing/charge-bills//pay","status":500,"error":"Internal Server Error","requestId":"d50900c2-87"} |
