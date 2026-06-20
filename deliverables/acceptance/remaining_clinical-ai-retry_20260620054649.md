# Remaining Public API Acceptance Transcript

- generatedAt: 20260620054649
- stage: clinical-ai-retry
- gateway: http://172.19.0.4:8080
- strictLive: 1
- curlTimeoutSeconds: 25

| Step | Endpoint | Result |
|------|----------|--------|
- state: loaded /root/work/deliverables/acceptance/remaining_api_state.env
- state: loaded /root/work/deliverables/acceptance/remaining_api_state.env
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| doctor login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- doctor login: captured accessToken=[REDACTED]
| admin login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- admin login: captured accessToken=[REDACTED]
- clinical ai retry state: captured medicalTaskId=9
| medical tech ai report generate retry | `/api/medical-tech/tasks/{id}/ai-preliminary-reports/generate` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"e61b9751-c625-4deb-8e17-5ad064c7ca9e","timestamp":"2026-06-20T05:46:50.434225242Z"} |
| medical tech image analysis retry | `/api/medical-tech/tasks/{id}/image-analysis` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"ba794a3d-d78a-415c-bfc9-cb387a4fa4c8","timestamp":"2026-06-20T05:46:50.568282666Z"} |
- state: saved /root/work/deliverables/acceptance/remaining_api_state.env

## Result

LIVE_REMAINING_ASSERTION_FAIL: 2 required live assertion(s) failed.
