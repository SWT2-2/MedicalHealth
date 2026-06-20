# Remaining Public API Acceptance Transcript

- generatedAt: 20260620053943
- stage: foundation
- gateway: http://172.19.0.4:8080
- strictLive: 1
- curlTimeoutSeconds: 25

| Step | Endpoint | Result |
|------|----------|--------|
- state: no previous state file
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| patient login | `/api/patient/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- patient login: captured accessToken=[REDACTED]
- patient login: captured patientId=1
| doctor login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- doctor login: captured accessToken=[REDACTED]
| admin login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- admin login: captured accessToken=[REDACTED]
- admin login: captured refreshToken=[REDACTED]
| auth refresh | `/api/auth/refresh` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| auth me | `/api/auth/me` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| auth permissions | `/api/auth/permissions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| auth switch role | `/api/auth/switch-role` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| patient profile get | `/api/patient/profile` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| patient profile update | `/api/patient/profile` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| patient compat info | `/api/patient/info` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| triage compat consult | `/api/triage/consult` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog departments list | `/api/catalog/departments` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog department create | `/api/catalog/departments` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog department update | `/api/catalog/departments/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog staff list | `/api/catalog/staff` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog staff create | `/api/catalog/staff` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog staff detail | `/api/catalog/staff/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog staff update | `/api/catalog/staff/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog staff disable | `/api/catalog/staff/{id}/disable` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog doctor create | `/api/catalog/staff/doctors` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog doctor update | `/api/catalog/staff/doctors/{doctorProfileId}` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"73835f01-e621-4a4e-a644-b0cba92903eb","timestamp":"2026-06-20T05:39:51.281109770Z"} |
| catalog doctors list | `/api/catalog/doctors` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog doctor detail | `/api/catalog/doctors/{id}` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"c38569c4-eaae-4c95-9ea8-25c59e29da7d","timestamp":"2026-06-20T05:39:51.594473901Z"} |
| doctor compat list | `/api/doctor/list` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| doctor compat detail | `/api/doctor/detail` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"9a70365d-ea33-4354-bb8c-c15a087189ff","timestamp":"2026-06-20T05:39:51.834656951Z"} |
| catalog schedule create | `/api/catalog/schedules` | LIVE_ASSERT_FAIL HTTP_400 code=VALIDATION_FAILED message=请求体无法解析 body={"code":"VALIDATION_FAILED","message":"请求体无法解析","traceId":"dd034b34-c533-4c77-b17a-ecf369b608f3","timestamp":"2026-06-20T05:39:51.952457115Z"} |
| catalog schedule update | `/api/catalog/schedules/{id}` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"40f85f3b-4a73-4f5f-a64e-c6cd14803cda","timestamp":"2026-06-20T05:39:52.103283661Z"} |
| catalog schedule available filtered | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule suggestion create | `/api/catalog/schedule-suggestions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule suggestion list | `/api/catalog/schedule-suggestions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule suggestion detail | `/api/catalog/schedule-suggestions/{draftId}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule suggestion apply | `/api/catalog/schedule-suggestions/{draftId}/apply` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog medicines list | `/api/catalog/medicines` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog medical items list | `/api/catalog/medical-items` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog prescription templates list | `/api/catalog/prescription-templates` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| catalog prescription template detail | `/api/catalog/prescription-templates/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation create | `/api/patient/pre-consultations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- pre consultation create: captured sessionId=26
| pre consultation message | `/api/patient/pre-consultations/{id}/messages` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation detail | `/api/patient/pre-consultations/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation triage | `/api/patient/pre-consultations/{id}/triage` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule available | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule available: captured scheduleId=1
- schedule available: captured departmentId=1
- schedule available: captured doctorProfileId=1
| registration create REST | `/api/registrations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration create REST: captured registrationId=22
- registration create REST: captured chargeBillId=44
| registration bill pay | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| registrations list REST | `/api/registrations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| queue list | `/api/registrations/queue` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- queue list: captured queueTicketId=20
| queue explicit call | `/api/registrations/queue/{ticketId}/call` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| queue skip | `/api/registrations/queue/{ticketId}/skip` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| queue recall | `/api/registrations/queue/{ticketId}/recall` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| queue accept | `/api/registrations/queue/{ticketId}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| queue complete | `/api/registrations/queue/{ticketId}/complete` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| registration compat create | `/api/registration/create` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| registration compat cancel | `/api/registration/cancel` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| auth logout | `/api/auth/logout` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- state: saved /root/work/deliverables/acceptance/remaining_api_state.env

## Result

LIVE_REMAINING_ASSERTION_FAIL: 5 required live assertion(s) failed.
