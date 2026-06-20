# Staged Acceptance Transcript

- generatedAt: 20260619190739
- stage: record-ai-clinical-finish
- gateway: http://172.19.0.5:8080
- strictLive: 1
- curlTimeoutSeconds: 25

| Step | Endpoint | Result |
|------|----------|--------|
- record-ai state: loaded /root/work/deliverables/acceptance/staged_record_ai_state.env
- record-ai state: captured visitCaseId=19
- record-ai state: captured patientId=1
- record-ai state: captured doctorToken=<redacted-token>
| archive prerequisite medical tech task lookup | `/api/medical-tech/tasks?taskType=EXAMINATION` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:07:57.777+00:00","path":"/api/medical-tech/tasks","status":500,"error":"Internal Server Error","requestId":"f50b4d0e-131"} |
- archive prerequisite medical tech task lookup: missing required medicalTaskIdForChargeBill
| archive prerequisite treatment task lookup | `/api/treatment/tasks?taskType=TREATMENT` | LIVE_ASSERT_FAIL HTTP_500 code=N/A message=N/A body={"timestamp":"2026-06-19T19:08:18.294+00:00","path":"/api/treatment/tasks","status":500,"error":"Internal Server Error","requestId":"379a36f4-141"} |
- archive prerequisite treatment task lookup: missing required treatmentTaskIdForChargeBill
- record-ai state: saved /root/work/deliverables/acceptance/staged_record_ai_state.env

## Result

LIVE_STAGE_ASSERTION_FAIL: 4 required live assertion(s) failed.
