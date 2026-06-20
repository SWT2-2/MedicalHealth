# Staged Acceptance Transcript

- generatedAt: 20260620070146
- stage: record-ai-final
- gateway: http://172.19.0.7:8080
- strictLive: 1
- curlTimeoutSeconds: 20

| Step | Endpoint | Result |
|------|----------|--------|
- record-ai state: loaded /tmp/cloudclinic-record-ai-state.env
- record-ai state: captured visitCaseId=26
- record-ai state: captured patientId=1
- record-ai state: captured doctorToken=<redacted-token>
| AI stream session | `/api/ai/stream-sessions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- AI stream session: captured streamSessionNo=AIS3c214b78450c44788121d6a5f8476
| AI stream chunk | `/api/ai/stream-sessions/{sessionNo}/chunks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| AI stream final chunk | `/api/ai/stream-sessions/{sessionNo}/chunks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- AI stream final chunk: captured finalResult=chief complaint: cough. final diagnosis draft.
| medical record AI draft | `/api/medical-records/drafts/generate` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical record AI draft: captured draftId=5
| medical record save | `/api/medical-records` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical record save: captured recordId=4
| case archive readiness check | `/api/case-archives/check` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| case archive readiness check | `/api/case-archives/check` | LIVE_ASSERT_FAIL blocking_code=UNPAID |
| case archive | `/api/case-archives/archive` | LIVE_ASSERT_FAIL HTTP_409 code=STATE_CONFLICT message=case archive has blocking issues body={"code":"STATE_CONFLICT","message":"case archive has blocking issues","traceId":"e9764496-f119-4720-a0c3-023dcd1b53a4","timestamp":"2026-06-20T07:01:49.924677869Z"} |

## Result

LIVE_STAGE_ASSERTION_FAIL: 2 required live assertion(s) failed.
