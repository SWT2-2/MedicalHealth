# Staged Acceptance Transcript

- generatedAt: 20260620103425
- stage: record-ai-final
- gateway: http://172.19.0.5:8080
- strictLive: 1
- curlTimeoutSeconds: 20

| Step | Endpoint | Result |
|------|----------|--------|
- record-ai state: loaded /tmp/cloudclinic-staged-record-ai-state.env
- record-ai state: captured visitCaseId=57
- record-ai state: captured patientId=1
- record-ai state: captured doctorToken=<redacted-token>
| archive readiness replay | `internal medical-record archive-readiness` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| AI stream session | `/api/ai/stream-sessions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- AI stream session: captured streamSessionNo=AISff8bc63434974d2b96d9260bf6014
| AI stream chunk | `/api/ai/stream-sessions/{sessionNo}/chunks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| AI stream final chunk | `/api/ai/stream-sessions/{sessionNo}/chunks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- AI stream final chunk: captured finalResult=chief complaint: cough. final diagnosis draft.
| medical record AI draft | `/api/medical-records/drafts/generate` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical record AI draft: captured draftId=10
| medical record save | `/api/medical-records` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical record save: captured recordId=9
| case archive readiness check | `/api/case-archives/check` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- case archive readiness check: blocking[0].code is empty
| case archive | `/api/case-archives/archive` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |

## Result

LIVE_STAGE_ASSERTION_PASS: all record-ai-final steps returned successful business assertions.
