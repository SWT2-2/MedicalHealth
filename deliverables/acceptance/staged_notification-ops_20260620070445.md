# Staged Acceptance Transcript

- generatedAt: 20260620070445
- stage: notification-ops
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
| notification pull fallback | `/api/notifications/pull` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- notification pull fallback: captured nextCursor=3
| ops targets | `/api/ops/targets` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ops outbox aggregate | `/api/ops/events/outbox` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ops inbox aggregate | `/api/ops/events/inbox` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ops dead-letter aggregate | `/api/ops/events/dead-letters` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |

## Result

LIVE_STAGE_ASSERTION_PASS: all notification-ops steps returned successful business assertions.
