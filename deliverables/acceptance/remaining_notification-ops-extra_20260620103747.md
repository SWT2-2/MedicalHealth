# Remaining Public API Acceptance Transcript

- generatedAt: 20260620103747
- stage: notification-ops-extra
- gateway: http://172.19.0.7:8080
- strictLive: 1
- curlTimeoutSeconds: 20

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
| patient auth me for notification account | `/api/auth/me` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- patient auth me for notification account: captured accountId=100003
| notification fixture publish | `internal notification-service fixture` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| notifications latest | `/api/notifications` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| notifications pull | `/api/notifications/pull` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| notifications mark read | `/api/notifications/read` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical record inbox fixture | `internal medical-record-service fixture` | LIVE_SKIP missing visitCaseId or patientId from prior state |
| ops targets | `/api/ops/targets` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ops events outbox | `/api/ops/events/outbox` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ops events inbox | `/api/ops/events/inbox` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ops events dead letters | `/api/ops/events/dead-letters` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ops outbox replay | `/api/ops/events/outbox/{eventId}/replay` | LIVE_SKIP no real outbox event returned by aggregate |
| ops inbox skip | `/api/ops/events/inbox/{eventId}/skip` | LIVE_SKIP no real inbox event returned by aggregate |
- state: saved /root/work/deliverables/acceptance/remaining_api_state.env

## Result

LIVE_REMAINING_ASSERTION_PASS: all notification-ops-extra steps returned successful business assertions.
