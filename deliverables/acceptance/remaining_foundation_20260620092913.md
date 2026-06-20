# Remaining Public API Acceptance Transcript

- generatedAt: 20260620092913
- stage: foundation
- gateway: http://172.19.0.9:8080
- strictLive: 1
- curlTimeoutSeconds: 20

| Step | Endpoint | Result |
|------|----------|--------|
- state: no previous state file
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| patient login | `/api/patient/login` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-20T09:29:13.624+00:00","path":"/api/patient/login","status":500,"error":"Internal Server Error","requestId":"9d715919-3"} |
- patient login: missing required accessToken

## Result

LIVE_REMAINING_ASSERTION_FAIL: 2 required live assertion(s) failed.
