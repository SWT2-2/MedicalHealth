# Staged Acceptance Transcript

- generatedAt: 20260620065101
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
- pre consultation create: captured sessionId=35
| pre consultation message | `/api/patient/pre-consultations/{id}/messages` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation triage | `/api/patient/pre-consultations/{id}/triage` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule lookup | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule lookup: captured scheduleId=2
| registration create | `/api/registration/create` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration create: captured registrationId=32
- registration create: captured chargeBillId=59
| registration payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| registration paid status | `/api/registration/list` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration paid status: captured queueTicketId=28
| queue call next | `/api/registrations/queue/call-next` | LIVE_ASSERT_FAIL HTTP_403 code=FORBIDDEN message=无权访问 body={"code":"FORBIDDEN","message":"无权访问","traceId":"739e09ef-ba94-4c32-a90f-1914028cdcda","timestamp":"2026-06-20T06:51:13.842660131Z"} |
- queue call next: missing required queueTicketId
| queue accept | `/api/registrations/queue/{ticketId}/accept` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"88178050-0f3f-432d-aa44-914b244fb2c9","timestamp":"2026-06-20T06:51:13.988177994Z"} |
| visit case lookup | `/api/outpatient/visit-cases/by-registration` | LIVE_ASSERT_FAIL HTTP_403 code=FORBIDDEN message=无权访问 body={"code":"FORBIDDEN","message":"无权访问","traceId":"63ff5077-3fed-473d-a719-e7270d7a93e3","timestamp":"2026-06-20T06:51:14.123400236Z"} |
- visit case lookup: missing required visitCaseId
| doctor initial consultation | `/api/outpatient/visit-cases/{id}/initial-consultation` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"baa47af5-04a4-4c84-81b2-29d86e61dd7e","timestamp":"2026-06-20T06:51:14.260112761Z"} |
| doctor diagnosis | `/api/outpatient/visit-cases/{id}/diagnoses` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"38a15e17-528b-4583-96b1-346f8d80bfff","timestamp":"2026-06-20T06:51:14.370743555Z"} |
| prescription create | `/api/prescriptions` | LIVE_ASSERT_FAIL HTTP_400 code=VALIDATION_FAILED message=请求体无法解析 body={"code":"VALIDATION_FAILED","message":"请求体无法解析","traceId":"db8929cd-bbad-46a3-8d1e-95415ac4e1b8","timestamp":"2026-06-20T06:51:14.756340408Z"} |
- prescription create: missing required prescriptionId
| prescription AI review | `/api/prescriptions/{id}/ai-review` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"285170f6-3f40-4935-afe0-affc3a5a931f","timestamp":"2026-06-20T06:51:14.947882238Z"} |
- prescription AI review: missing required aiReviewId
| prescription confirm | `/api/prescriptions/{id}/confirm` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"1efd814f-a199-49cf-8cc1-53443a3e0e5e","timestamp":"2026-06-20T06:51:15.091175271Z"} |
- prescription confirm: missing required chargeBillId
| prescription payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"50b2f084-ca37-4b74-a822-aff81d86906a","timestamp":"2026-06-20T06:51:15.244559247Z"} |
| pharmacy order lookup | `/api/pharmacy/dispense-orders` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS attempt=1 |
- pharmacy order lookup: missing required dispenseOrderIdForPrescription

## Result

LIVE_STAGE_ASSERTION_FAIL: 15 required live assertion(s) failed.
