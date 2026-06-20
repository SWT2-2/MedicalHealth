# Staged Acceptance Transcript

- generatedAt: 20260619191513
- stage: notification-ops
- gateway: http://172.19.0.5:8080
- strictLive: 1
- curlTimeoutSeconds: 25

| Step | Endpoint | Result |
|------|----------|--------|
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| patient registration | `/api/patient/register` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:15:14.728+00:00","path":"/api/patient/register","status":500,"error":"Internal Server Error","requestId":"7189efeb-3"} |
- patient registration: missing required accountBindingStatus
| patient login | `/api/patient/login` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:15:16.109+00:00","path":"/api/patient/login","status":500,"error":"Internal Server Error","requestId":"5c4492b4-4"} |
- patient login: missing required accessToken
- patient login: missing required patientId
| doctor login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- doctor login: captured accessToken=<redacted-token>
| admin login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- admin login: captured accessToken=<redacted-token>
| notification pull fallback | `/api/notifications/pull` | LIVE_ASSERT_FAIL HTTP_401 code=AUTH_REQUIRED message=未登录或登录已过期 body={"code":"AUTH_REQUIRED","message":"未登录或登录已过期","data":null,"traceId":"776be383-63a3-440e-a6ea-5702e37e3298","error":null,"timestamp":"2026-06-19T19:15:16.688829556Z"} |
- notification pull fallback: missing required nextCursor
| ops targets | `/api/ops/targets` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ops outbox aggregate | `/api/ops/events/outbox` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ops inbox aggregate | `/api/ops/events/inbox` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ops dead-letter aggregate | `/api/ops/events/dead-letters` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |

## Result

LIVE_STAGE_ASSERTION_FAIL: 7 required live assertion(s) failed.
