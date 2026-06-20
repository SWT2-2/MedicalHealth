# Staged Acceptance Transcript

- generatedAt: 20260619191412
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
| AI stream session | `/api/ai/stream-sessions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- AI stream session: captured streamSessionNo=AISf797e2bcefcf4f28a8e0f0ae15e31
| AI stream chunk | `/api/ai/stream-sessions/{sessionNo}/chunks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| AI stream final chunk | `/api/ai/stream-sessions/{sessionNo}/chunks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- AI stream final chunk: captured finalResult=chief complaint: cough. final diagnosis draft.
| medical record AI draft | `/api/medical-records/drafts/generate` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical record AI draft: captured draftId=3
| medical record save | `/api/medical-records` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical record save: captured recordId=2
| case archive readiness check | `/api/case-archives/check` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- case archive readiness check: blocking[0].code is empty
| case archive | `/api/case-archives/archive` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |

## Result

LIVE_STAGE_ASSERTION_PASS: all record-ai-final steps returned successful business assertions.
