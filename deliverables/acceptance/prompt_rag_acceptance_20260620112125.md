# Prompt/RAG Acceptance Transcript

- generatedAt: 20260620112125
- gateway: http://172.19.0.5:8080
- strictLive: 1
- curlTimeoutSeconds: 20

| Step | Endpoint | Result |
|------|----------|--------|
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| admin login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- admin login: captured accessToken=<redacted-token>
| prompt create draft | `/api/ai/prompt-templates` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prompt create draft: captured templateId=23
- prompt create draft: captured draftVersion=triage-v10
| prompt patch new draft version | `/api/ai/prompt-templates/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prompt patch new draft version: captured editedVersion=triage-v11
| prompt versions list | `/api/ai/prompt-templates/{id}/versions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| prompt publish | `/api/ai/prompt-templates/{id}/publish` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prompt publish: activeVersion matched triage-v11
| prompt templates list | `/api/ai/prompt-templates` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| knowledge document import | `/api/ai/knowledge/documents` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- knowledge document import: captured documentId=8
| knowledge chunks list | `/api/ai/knowledge/documents/{id}/chunks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| embedding job create | `/api/ai/knowledge/documents/{id}/embedding-jobs` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- embedding job create: captured jobNo=EMB89b1e26e65664903ad7b2f002042
| embedding job execute | `/api/ai/knowledge/embedding-jobs/{jobNo}/execute` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- embedding job execute: captured indexVersion=mock-emb89b1e26e65664903ad7b2f002042
| vector index enabled | `/api/ai/knowledge/vector-indexes/{indexVersion}/enabled` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| vector index activate | `/api/ai/knowledge/vector-indexes/{indexVersion}/activate` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| rag query hit | `/api/ai/knowledge/rag/query` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- rag query hit: hit matched true
| ai invoke with prompt and rag | `/api/ai/scenes/invoke` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai invoke with prompt and rag: captured aiRecordId=47
- ai invoke with prompt and rag: promptVersion matched triage-v11
- ai invoke with prompt and rag: ragHit matched true
| ai record detail | `/api/ai/records/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai record detail: promptVersion matched triage-v11

## Result

LIVE_STAGE_ASSERTION_PASS: prompt template management, RAG indexing, query and AI invocation passed through API Gateway.
