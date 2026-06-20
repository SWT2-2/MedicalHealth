# Staged Acceptance Transcript

- generatedAt: 20260619191324
- stage: record-ai-final
- gateway: http://172.19.0.5:8080
- strictLive: 1
- curlTimeoutSeconds: 25

| Step | Endpoint | Result |
|------|----------|--------|
- record-ai state: loaded /root/work/deliverables/acceptance/staged_record_ai_state.env
- record-ai state: captured visitCaseId=19
- record-ai state: captured patientId=1
- record-ai state: captured doctorToken=<redacted-token>
| AI stream session | `/api/ai/stream-sessions` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:13:27.209+00:00","path":"/api/ai/stream-sessions","status":500,"error":"Internal Server Error","requestId":"deda9d62-27"} |
- AI stream session: missing required streamSessionNo
| medical record AI draft | `/api/medical-records/drafts/generate` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:13:30.444+00:00","path":"/api/medical-records/drafts/generate","status":500,"error":"Internal Server Error","requestId":"9e30dff0-28"} |
- medical record AI draft: missing required draftId
| medical record save | `/api/medical-records` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:13:33.606+00:00","path":"/api/medical-records","status":500,"error":"Internal Server Error","requestId":"0591a1de-29"} |
- medical record save: missing required recordId
| case archive readiness check | `/api/case-archives/check` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:13:36.773+00:00","path":"/api/case-archives/check","status":500,"error":"Internal Server Error","requestId":"d09a287e-30"} |
- case archive readiness check: blocking[0].code is empty
| case archive | `/api/case-archives/archive` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:13:39.942+00:00","path":"/api/case-archives/archive","status":500,"error":"Internal Server Error","requestId":"90416a14-31"} |

## Result

LIVE_STAGE_ASSERTION_FAIL: 8 required live assertion(s) failed.
