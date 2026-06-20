# Staged Acceptance Transcript

- generatedAt: 20260620065727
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
| prescription service readiness | `/api/prescriptions/mine` | LIVE_ASSERT_FAIL HTTP_401 service not ready |
| pharmacy service readiness | `/api/pharmacy/dispense-orders` | LIVE_ASSERT_FAIL HTTP_401 service not ready |
| archive prerequisite prescription create | `/api/prescriptions` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-20T06:58:47.812+00:00","path":"/api/prescriptions","status":500,"error":"Internal Server Error","requestId":"f6c5343a-165"} |
- archive prerequisite prescription create: missing required prescriptionId
| archive prerequisite prescription AI review | `/api/prescriptions/{id}/ai-review` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-20T06:58:48.053+00:00","path":"/api/prescriptions//ai-review","status":500,"error":"Internal Server Error","requestId":"a967bfb0-166"} |
- archive prerequisite prescription AI review: missing required aiReviewId
| archive prerequisite prescription confirm | `/api/prescriptions/{id}/confirm` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-20T06:58:48.177+00:00","path":"/api/prescriptions//confirm","status":500,"error":"Internal Server Error","requestId":"a1338485-167"} |
- archive prerequisite prescription confirm: missing required chargeBillId
| archive prerequisite prescription payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"83e60841-be99-4e60-9d29-e1f202fcf0f8","timestamp":"2026-06-20T06:58:48.308969198Z"} |
| archive prerequisite pharmacy order lookup | `/api/pharmacy/dispense-orders` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-20T06:59:06.737+00:00","path":"/api/pharmacy/dispense-orders","status":500,"error":"Internal Server Error","requestId":"32dc58e2-178"} |
- archive prerequisite pharmacy order lookup: missing required dispenseOrderIdForPrescription
- record-ai state: saved /tmp/cloudclinic-record-ai-state.env

## Result

LIVE_STAGE_ASSERTION_FAIL: 11 required live assertion(s) failed.
