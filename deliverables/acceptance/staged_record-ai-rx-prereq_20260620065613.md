# Staged Acceptance Transcript

- generatedAt: 20260620065613
- stage: record-ai-rx-prereq
- gateway: http://172.19.0.7:8080
- strictLive: 1
- curlTimeoutSeconds: 20

| Step | Endpoint | Result |
|------|----------|--------|
- record-ai state: loaded /tmp/cloudclinic-record-ai-state.env
- record-ai state: captured visitCaseId=26
- record-ai state: captured patientId=1
- record-ai state: captured doctorToken=<redacted-token>
| archive prerequisite prescription create | `/api/prescriptions` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-20T06:56:13.651+00:00","path":"/api/prescriptions","status":500,"error":"Internal Server Error","requestId":"6e607b1f-110"} |
- archive prerequisite prescription create: missing required prescriptionId
| archive prerequisite prescription AI review | `/api/prescriptions/{id}/ai-review` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-20T06:56:13.979+00:00","path":"/api/prescriptions//ai-review","status":500,"error":"Internal Server Error","requestId":"93d7b438-111"} |
- archive prerequisite prescription AI review: missing required aiReviewId
| archive prerequisite prescription confirm | `/api/prescriptions/{id}/confirm` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-20T06:56:14.111+00:00","path":"/api/prescriptions//confirm","status":500,"error":"Internal Server Error","requestId":"4ec3a308-112"} |
- archive prerequisite prescription confirm: missing required chargeBillId
| archive prerequisite prescription payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"38905fa4-60e8-4755-96dd-a4319edd92ec","timestamp":"2026-06-20T06:56:14.238375286Z"} |
| archive prerequisite pharmacy order lookup | `/api/pharmacy/dispense-orders` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-20T06:56:34.299+00:00","path":"/api/pharmacy/dispense-orders","status":500,"error":"Internal Server Error","requestId":"e6f04982-123"} |
- archive prerequisite pharmacy order lookup: missing required dispenseOrderIdForPrescription
- record-ai state: saved /tmp/cloudclinic-record-ai-state.env

## Result

LIVE_STAGE_ASSERTION_FAIL: 9 required live assertion(s) failed.
