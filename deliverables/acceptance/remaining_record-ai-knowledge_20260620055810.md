# Remaining Public API Acceptance Transcript

- generatedAt: 20260620055810
- stage: record-ai-knowledge
- gateway: http://172.19.0.4:8080
- strictLive: 1
- curlTimeoutSeconds: 25

| Step | Endpoint | Result |
|------|----------|--------|
- state: loaded /root/work/deliverables/acceptance/remaining_api_state.env
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| patient login | `/api/patient/login` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-20T05:58:12.459+00:00","path":"/api/patient/login","status":500,"error":"Internal Server Error","requestId":"5dedfb72-2"} |
- patient login: missing required accessToken

## Result

LIVE_REMAINING_ASSERTION_FAIL: 2 required live assertion(s) failed.
