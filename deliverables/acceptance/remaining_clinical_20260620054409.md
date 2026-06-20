# Remaining Public API Acceptance Transcript

- generatedAt: 20260620054409
- stage: clinical
- gateway: http://172.19.0.4:8080
- strictLive: 1
- curlTimeoutSeconds: 25

| Step | Endpoint | Result |
|------|----------|--------|
- state: loaded /root/work/deliverables/acceptance/remaining_api_state.env
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| patient login | `/api/patient/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- patient login: captured accessToken=[REDACTED]
- patient login: captured patientId=1
| doctor login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- doctor login: captured accessToken=[REDACTED]
| admin login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- admin login: captured accessToken=[REDACTED]
- admin login: captured refreshToken=[REDACTED]
| pre consultation create | `/api/patient/pre-consultations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- pre consultation create: captured sessionId=32
| pre consultation message | `/api/patient/pre-consultations/{id}/messages` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation detail | `/api/patient/pre-consultations/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation triage | `/api/patient/pre-consultations/{id}/triage` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule available | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule available: captured scheduleId=2
- schedule available: captured departmentId=2
- schedule available: captured doctorProfileId=2
| registration create REST | `/api/registrations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration create REST: captured registrationId=29
- registration create REST: captured chargeBillId=51
| registration bill pay | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| registrations list REST | `/api/registrations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| queue list | `/api/registrations/queue` | LIVE_ASSERT_FAIL HTTP_403 code=FORBIDDEN message=无权访问 body={"code":"FORBIDDEN","message":"无权访问","traceId":"ea75fe19-b994-4324-b976-de14a4863280","timestamp":"2026-06-20T05:44:15.146111498Z"} |
- queue list: missing required queueTicketId

## Result

LIVE_REMAINING_ASSERTION_FAIL: 2 required live assertion(s) failed.
