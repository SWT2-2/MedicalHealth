# Remaining Public API Acceptance Transcript

- generatedAt: 20260620055905
- stage: record-ai-knowledge
- gateway: http://172.19.0.4:8080
- strictLive: 1
- curlTimeoutSeconds: 25

| Step | Endpoint | Result |
|------|----------|--------|
- state: loaded /root/work/deliverables/acceptance/remaining_api_state.env
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| patient login | `/api/patient/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- patient login: captured accessToken=[REDACTED]
- patient login: captured patientId=1
| doctor login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- doctor login: captured accessToken=[REDACTED]
| admin login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- admin login: captured accessToken=[REDACTED]
- admin login: captured refreshToken=[REDACTED]
- record state: captured visitCaseId=22
- record state: captured patientId=1
| ai scene invoke | `/api/ai/scenes/invoke` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai scene invoke: captured aiRecordId=9
| ai record detail | `/api/ai/records/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai prompt templates | `/api/ai/prompt-templates` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai stream create | `/api/ai/stream-sessions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai stream create: captured streamNo=AIS6b6e31d435dd4f689debd441769f6
| ai stream append chunk | `/api/ai/stream-sessions/{sessionNo}/chunks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai stream append final chunk | `/api/ai/stream-sessions/{sessionNo}/chunks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai stream status | `/api/ai/stream-sessions/{sessionNo}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai stream events | `/api/ai/stream-sessions/{sessionNo}/events` | LIVE_ASSERT_PASS HTTP_200 sse |
| medical record draft generate REST | `/api/medical-records/drafts/generate` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical record draft generate REST: captured draftId=4
| medical record draft generate compat | `/api/medical-record/generate` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical record save REST | `/api/medical-records` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical record save REST: captured recordId=3
| medical records list by visit | `/api/medical-records` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical record compat list | `/api/medical-record/list` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical record detail REST | `/api/medical-records/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical record detail compat | `/api/medical-record/detail` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| case archive check | `/api/case-archives/check` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| case archive archive | `/api/case-archives/archive` | LIVE_ASSERT_PASS expected_state_conflict HTTP_409 code=STATE_CONFLICT |
| ai knowledge document create | `/api/ai/knowledge/documents` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai knowledge document create: captured knowledgeDocumentId=3
| ai knowledge documents list | `/api/ai/knowledge/documents` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai knowledge document detail | `/api/ai/knowledge/documents/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai knowledge document enabled | `/api/ai/knowledge/documents/{id}/enabled` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai knowledge chunks | `/api/ai/knowledge/documents/{id}/chunks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai embedding job create | `/api/ai/knowledge/documents/{id}/embedding-jobs` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai embedding job create: captured embeddingJobNo=EMB977a508ef5424638a61ab82dcf91
| ai embedding job execute | `/api/ai/knowledge/embedding-jobs/{jobNo}/execute` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai embedding job detail | `/api/ai/knowledge/embedding-jobs/{jobNo}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai vector indexes | `/api/ai/knowledge/vector-indexes` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai vector index enabled | `/api/ai/knowledge/vector-indexes/{indexVersion}/enabled` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai vector index activate | `/api/ai/knowledge/vector-indexes/{indexVersion}/activate` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai rag query | `/api/ai/knowledge/rag/query` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- state: saved /root/work/deliverables/acceptance/remaining_api_state.env

## Result

LIVE_REMAINING_ASSERTION_PASS: all record-ai-knowledge steps returned successful business assertions.
