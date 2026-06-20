# Staged Acceptance Transcript

- generatedAt: 20260619191040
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
| archive prerequisite medical tech task lookup | `/api/medical-tech/tasks?taskType=EXAMINATION` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS attempt=1 |
- archive prerequisite medical tech task lookup: captured medicalTaskIdForChargeBill=8
| archive prerequisite medical tech accept | `/api/medical-tech/tasks/{id}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite medical tech start | `/api/medical-tech/tasks/{id}/start` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite medical tech complete | `/api/medical-tech/tasks/{id}/complete` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite medical tech final result | `/api/medical-tech/tasks/{id}/final-result` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite treatment task lookup | `/api/treatment/tasks?taskType=TREATMENT` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS attempt=1 |
- archive prerequisite treatment task lookup: captured treatmentTaskIdForChargeBill=7
| archive prerequisite treatment accept | `/api/treatment/tasks/{id}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite treatment start | `/api/treatment/tasks/{id}/start` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite treatment execution record | `/api/treatment/tasks/{id}/execution-records` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| archive prerequisite treatment complete | `/api/treatment/tasks/{id}/complete` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- record-ai state: saved /root/work/deliverables/acceptance/staged_record_ai_state.env

## Result

LIVE_STAGE_ASSERTION_PASS: all record-ai-clinical-finish steps returned successful business assertions.
