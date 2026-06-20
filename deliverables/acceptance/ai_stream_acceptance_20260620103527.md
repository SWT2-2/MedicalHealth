# AI Stream Acceptance Transcript

- generatedAt: 20260620103527
- gateway: http://172.19.0.4:8080
- curlTimeoutSeconds: 20

| Step | Endpoint | Result |
|------|----------|--------|
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| admin login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- admin login: captured accessToken=<redacted-token>
| prompt create for stream scene | `/api/ai/prompt-templates` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prompt create for stream scene: captured templateId=22
- prompt create for stream scene: captured promptVersion=medical-record-draft-v7
| prompt publish for stream scene | `/api/ai/prompt-templates/{id}/publish` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prompt publish for stream scene: activeVersion matched medical-record-draft-v7
| stream create design fields | `/api/ai/stream-sessions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- stream create design fields: captured streamSessionNo=AIS3304f957b1d04dfd887cb47eb2e1f
- stream create design fields: captured aiRecordId=42
- stream create design fields: captured streamAccessToken=<redacted-token>
- stream create design fields: captured sseUrl=/api/ai/stream-sessions/AIS3304f957b1d04dfd887cb47eb2e1f/events?streamAccessToken=204d9ed0f7c34320b77e300008224122
- stream create design fields: captured streamStatusUrl=/api/ai/stream-sessions/AIS3304f957b1d04dfd887cb47eb2e1f
- stream create design fields: captured finalResultUrl=/api/ai/stream-sessions/AIS3304f957b1d04dfd887cb47eb2e1f/final-result
- stream create design fields: streamAuthClaims.scene matched MEDICAL_RECORD_DRAFT
| stream append chunk | `/api/ai/stream-sessions/{id}/chunks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- stream append chunk: captured sequenceNo=1
- stream append chunk: captured checksum=9aea4e46040749d872af23480bb75c26b1a90cc490b2c7b5beda5de2859a9e1f
| stream chunks replay | `/api/ai/stream-sessions/{id}/chunks?afterSequence=0` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- stream chunks replay: first sequence matched 1
| stream append final chunk | `/api/ai/stream-sessions/{id}/chunks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- stream append final chunk: status matched COMPLETED
- stream append final chunk: captured finalResult=chief complaint: cough three days. diagnosis draft: upper respiratory infection pending doctor review.
- stream append final chunk: second eventType matched final
| stream status completed | `/api/ai/stream-sessions/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- stream status completed: status matched COMPLETED
- stream status completed: nextSequence matched 3
| stream fragments replay | `/api/ai/stream-sessions/{id}/fragments` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- stream fragments replay: terminalStatus matched COMPLETED
- stream fragments replay: nextSequence matched 3
| stream SSE events | `/api/ai/stream-sessions/{id}/events` | LIVE_ASSERT_PASS HTTP_200 contains=event:final |
| stream SSE complete | `/api/ai/stream-sessions/{id}/events` | LIVE_ASSERT_PASS HTTP_200 contains=event:complete |
| stream final result | `/api/ai/stream-sessions/{id}/final-result` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- stream final result: finalVersion matched 1
- stream final result: captured checksum=838921ede56597e6af71c7dccbe03360178870ed80c3686acbc749e2d513776e
| ai records list by business object | `/api/ai/records` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai records list by business object: aiRecordId matched 42
| ai record detail | `/api/ai/records/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai record detail: captured springAiBoundary.adapter=MockStreamingAdapter
| stream read token renew | `/api/ai/stream-sessions/{id}/read-token` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- stream read token renew: captured renewedStreamAccessToken=<redacted-token>
- stream read token renew: streamAccessToken changed
| stream create for cancel | `/api/ai/stream-sessions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- stream create for cancel: captured streamSessionNo=AIS4d10ec5e85344e16abd2a2f55b22f
| stream cancel | `/api/ai/stream-sessions/{id}/cancel` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- stream cancel: status matched CANCELLED
- stream cancel: captured failureReason=acceptance reconnect abandoned
| cancelled stream record list | `/api/ai/records` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- cancelled stream record list: aiRecordId matched 43

LIVE_STAGE_ASSERTION_PASS: AI stream create, token, chunks, fragments, SSE, final result, records and cancel flow passed through API Gateway.
