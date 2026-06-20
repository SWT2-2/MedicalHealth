# Remaining Public API Acceptance Transcript

- generatedAt: 20260620054507
- stage: clinical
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
| pre consultation create | `/api/patient/pre-consultations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- pre consultation create: captured sessionId=33
| pre consultation message | `/api/patient/pre-consultations/{id}/messages` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation detail | `/api/patient/pre-consultations/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation triage | `/api/patient/pre-consultations/{id}/triage` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule create for visit | `/api/catalog/schedules` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule available: captured scheduleId=21
- schedule available: captured departmentId=1
- schedule available: captured doctorProfileId=1
| registration create REST | `/api/registrations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration create REST: captured registrationId=30
- registration create REST: captured chargeBillId=52
| registration bill pay | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| registrations list REST | `/api/registrations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| queue list | `/api/registrations/queue` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- queue list: captured queueTicketId=26
| clinical queue call | `/api/registrations/queue/{ticketId}/call` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| clinical queue accept | `/api/registrations/queue/{ticketId}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| outpatient visit case by registration | `/api/outpatient/visit-cases/by-registration` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- outpatient visit case by registration: captured visitCaseId=21
| outpatient visit case detail | `/api/outpatient/visit-cases/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| outpatient visit overviews mine | `/api/outpatient/visit-overviews/mine` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| outpatient doctor visit overviews | `/api/outpatient/doctor/visit-overviews` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| outpatient initial consultation | `/api/outpatient/visit-cases/{id}/initial-consultation` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| outpatient diagnosis | `/api/outpatient/visit-cases/{id}/diagnoses` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| outpatient ai suggestion | `/api/outpatient/visit-cases/{id}/ai-suggestions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| clinical examination order | `/api/outpatient/visit-cases/{id}/medical-orders/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- clinical examination order: captured chargeBillId=53
| clinical examination bill pay | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| clinical treatment order | `/api/outpatient/visit-cases/{id}/medical-orders/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- clinical treatment order: captured chargeBillId=54
| clinical treatment bill pay | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical tech tasks by type | `/api/medical-tech/tasks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical tech tasks by type: captured medicalTaskId=9
| medical tech task detail | `/api/medical-tech/tasks/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical tech tasks mine | `/api/medical-tech/tasks/mine` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical tech sample collect | `/api/medical-tech/tasks/{id}/sample-collect` | LIVE_ASSERT_PASS expected_state_conflict HTTP_409 code=STATE_CONFLICT |
| medical tech accept | `/api/medical-tech/tasks/{id}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical tech start | `/api/medical-tech/tasks/{id}/start` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical tech ai report create | `/api/medical-tech/tasks/{id}/ai-preliminary-reports` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- medical tech ai report create: captured reportId=1
| medical tech ai report review | `/api/medical-tech/ai-preliminary-reports/{id}/review` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical tech ai report generate | `/api/medical-tech/tasks/{id}/ai-preliminary-reports/generate` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"16ada576-409a-4c3f-9380-e5c5a9da404c","timestamp":"2026-06-20T05:45:18.939865933Z"} |
| medical tech image analysis | `/api/medical-tech/tasks/{id}/image-analysis` | LIVE_ASSERT_FAIL HTTP_500 code=INTERNAL_ERROR message=系统内部错误 body={"code":"INTERNAL_ERROR","message":"系统内部错误","traceId":"e8f40606-cf32-49e8-97e1-983f8f4cc9b9","timestamp":"2026-06-20T05:45:19.074732548Z"} |
| medical tech complete | `/api/medical-tech/tasks/{id}/complete` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| medical tech final result | `/api/medical-tech/tasks/{id}/final-result` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment tasks by type | `/api/treatment/tasks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- treatment tasks by type: captured treatmentTaskId=8
| treatment task detail | `/api/treatment/tasks/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment tasks mine | `/api/treatment/tasks/mine` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment accept | `/api/treatment/tasks/{id}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment start | `/api/treatment/tasks/{id}/start` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment execution record create | `/api/treatment/tasks/{id}/execution-records` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment execution records list | `/api/treatment/tasks/{id}/execution-records` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment complete | `/api/treatment/tasks/{id}/complete` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment execution record correct | `/api/treatment/execution-records/{id}/correct` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| clinical treatment review order | `/api/outpatient/visit-cases/{id}/medical-orders/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| clinical treatment review bill pay | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment review task lookup | `/api/treatment/tasks` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- treatment review task lookup: captured reviewTaskId=9
| treatment review accept | `/api/treatment/tasks/{id}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment review start | `/api/treatment/tasks/{id}/start` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment manual review resolve | `/api/treatment/tasks/{id}/manual-reviews/resolve` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| treatment manual reviews list | `/api/treatment/tasks/{id}/manual-reviews` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- state: saved /root/work/deliverables/acceptance/remaining_api_state.env

## Result

LIVE_REMAINING_ASSERTION_FAIL: 2 required live assertion(s) failed.
