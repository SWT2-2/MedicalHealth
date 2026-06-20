# Staged Acceptance Transcript

- generatedAt: 20260620094753
- stage: record-ai-final
- gateway: http://172.19.0.4:8080
- strictLive: 1
- curlTimeoutSeconds: 20

| Step | Endpoint | Result |
|------|----------|--------|
- record-ai state: loaded /tmp/cloudclinic-staged-record-ai-state.env
- record-ai state: captured visitCaseId=41
- record-ai state: captured patientId=1
- record-ai state: captured doctorToken=<redacted-token>
| AI stream session | `/api/ai/stream-sessions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- AI stream session: captured streamSessionNo=AISad9f6853706546959f0bd1eb24012
| AI stream chunk | `/api/ai/stream-sessions/{sessionNo}/chunks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| AI stream final chunk | `/api/ai/stream-sessions/{sessionNo}/chunks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- AI stream final chunk: captured finalResult=chief complaint: cough. final diagnosis draft.
| medical record AI draft | `/api/medical-records/drafts/generate` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical record AI draft: captured draftId=6
| medical record save | `/api/medical-records` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical record save: captured recordId=5
| case archive readiness check | `/api/case-archives/check` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| case archive readiness check | `/api/case-archives/check` | LIVE_ASSERT_FAIL blocking_code=UNPAID |
| case archive | `/api/case-archives/archive` | LIVE_ASSERT_FAIL HTTP_409 code=STATE_CONFLICT message=case archive has blocking issues body={"code":"STATE_CONFLICT","message":"case archive has blocking issues","traceId":"451aca49-1b54-4125-b3f9-d092243329cd","timestamp":"2026-06-20T09:47:57.507751707Z"} |

## Result

LIVE_STAGE_ASSERTION_FAIL: 2 required live assertion(s) failed.
