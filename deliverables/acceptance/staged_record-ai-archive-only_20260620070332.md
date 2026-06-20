# Staged Acceptance Transcript

- generatedAt: 20260620070332
- stage: record-ai-archive-only
- gateway: http://172.19.0.7:8080
- strictLive: 1
- curlTimeoutSeconds: 20

| Step | Endpoint | Result |
|------|----------|--------|
- record-ai state: loaded /tmp/cloudclinic-record-ai-state.env
- record-ai state: captured visitCaseId=26
- record-ai state: captured patientId=1
- record-ai state: captured doctorToken=<redacted-token>
| case archive readiness check | `/api/case-archives/check` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- case archive readiness check: blocking[0].code is empty
| case archive | `/api/case-archives/archive` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |

## Result

LIVE_STAGE_ASSERTION_PASS: all record-ai-archive-only steps returned successful business assertions.
