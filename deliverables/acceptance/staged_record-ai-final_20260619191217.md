# Staged Acceptance Transcript

- generatedAt: 20260619191217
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
| AI stream session | `/api/ai/stream-sessions` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:12:31.574+00:00","path":"/api/ai/stream-sessions","status":500,"error":"Internal Server Error","requestId":"925e460a-22"} |
- AI stream session: missing required streamSessionNo
| medical record AI draft | `/api/medical-records/drafts/generate` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:12:34.797+00:00","path":"/api/medical-records/drafts/generate","status":500,"error":"Internal Server Error","requestId":"fd39e031-23"} |
- medical record AI draft: missing required draftId
| medical record save | `/api/medical-records` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:12:37.964+00:00","path":"/api/medical-records","status":500,"error":"Internal Server Error","requestId":"e58028b6-24"} |
- medical record save: missing required recordId
| case archive readiness check | `/api/case-archives/check` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:12:41.132+00:00","path":"/api/case-archives/check","status":500,"error":"Internal Server Error","requestId":"4ae01af4-25"} |
- case archive readiness check: blocking[0].code is empty
| case archive | `/api/case-archives/archive` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:12:44.301+00:00","path":"/api/case-archives/archive","status":500,"error":"Internal Server Error","requestId":"a8dfac58-26"} |

## Result

LIVE_STAGE_ASSERTION_FAIL: 8 required live assertion(s) failed.
