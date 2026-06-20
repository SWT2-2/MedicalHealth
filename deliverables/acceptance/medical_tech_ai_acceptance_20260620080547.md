# Medical Tech AI Acceptance Transcript

- generatedAt: 20260620080547
- gateway: http://172.19.0.6:8080
- curlTimeoutSeconds: 25

| Step | Endpoint | Result |
|------|----------|--------|
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| patient login | `/api/patient/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- patient login: captured patientToken=<redacted>
- patient login: captured patientId=1
| doctor login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- doctor login: captured doctorToken=<redacted>
| admin login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- admin login: captured adminToken=<redacted>
| prompt create EXAMINATION_REPORT_ASSIST | `/api/ai/prompt-templates` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prompt create EXAMINATION_REPORT_ASSIST: captured templateId=14
- prompt create EXAMINATION_REPORT_ASSIST: captured version=examination-report-assist-v2
| prompt publish EXAMINATION_REPORT_ASSIST | `/api/ai/prompt-templates/{id}/publish` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prompt publish EXAMINATION_REPORT_ASSIST: activeVersion matched examination-report-assist-v2
| prompt create IMAGE_ANALYSIS | `/api/ai/prompt-templates` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prompt create IMAGE_ANALYSIS: captured templateId=15
- prompt create IMAGE_ANALYSIS: captured version=image-analysis-v2
| prompt publish IMAGE_ANALYSIS | `/api/ai/prompt-templates/{id}/publish` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prompt publish IMAGE_ANALYSIS: activeVersion matched image-analysis-v2
| pre consultation create | `/api/patient/pre-consultations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- pre consultation create: captured sessionId=39
| pre consultation triage | `/api/patient/pre-consultations/{id}/triage` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule create | `/api/catalog/schedules` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule: captured scheduleId=26
| registration create | `/api/registration/create` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration create: captured registrationId=36
- registration create: captured chargeBillId=69
| registration payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| queue call next | `/api/registrations/queue/call-next` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- queue call next: captured queueTicketId=32
| queue accept | `/api/registrations/queue/{ticketId}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| visit case lookup | `/api/outpatient/visit-cases/by-registration` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- visit case lookup: captured visitCaseId=27
| doctor initial consultation | `/api/outpatient/visit-cases/{id}/initial-consultation` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| doctor diagnosis | `/api/outpatient/visit-cases/{id}/diagnoses` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| examination order confirm | `/api/outpatient/visit-cases/{id}/medical-orders/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- examination order confirm: captured chargeBillId=70
- examination order confirm: captured medicalOrderId=24
| examination order payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- examination order payment: captured paymentRecordId=65
| medical tech task lookup | `/api/medical-tech/tasks?taskType=EXAMINATION` | LIVE_ASSERT_PASS HTTP_200 taskId=12 attempt=1 |
| medical tech accept | `/api/medical-tech/tasks/{id}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical tech start | `/api/medical-tech/tasks/{id}/start` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical tech complete | `/api/medical-tech/tasks/{id}/complete` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai preliminary report generate | `/api/medical-tech/tasks/{id}/ai-preliminary-reports/generate` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai preliminary report generate: captured reportId=4
- ai preliminary report generate: captured aiRecordId=15
- ai preliminary report generate: status matched READY_FOR_REVIEW
| ai preliminary report review | `/api/medical-tech/ai-preliminary-reports/{id}/review` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai preliminary report review: status matched ADOPTED
| image analysis generate | `/api/medical-tech/tasks/{id}/image-analysis` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- image analysis generate: captured analysisId=1
- image analysis generate: captured aiRecordId=16
- image analysis generate: reviewStatus matched READY_FOR_REVIEW
- image analysis generate: overlayJson contains checksum
- image analysis generate: overlayJson contains boxes
| image analysis review | `/api/medical-tech/image-analysis/{id}/review` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- image analysis review: reviewStatus matched MODIFIED_ADOPTED
| medical tech final result | `/api/medical-tech/tasks/{id}/final-result` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical tech final result: captured finalResultId=8
| report ai record detail | `/api/ai/records/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- report ai record detail: scenario matched EXAMINATION_REPORT_ASSIST
| image ai record detail | `/api/ai/records/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- image ai record detail: scenario matched IMAGE_ANALYSIS

LIVE_STAGE_ASSERTION_PASS: medical-tech task, AI preliminary report, image overlay analysis, reviews and final result passed through API Gateway.
