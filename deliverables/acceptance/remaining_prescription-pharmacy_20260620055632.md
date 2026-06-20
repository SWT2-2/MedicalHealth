# Remaining Public API Acceptance Transcript

- generatedAt: 20260620055632
- stage: prescription-pharmacy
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
- pre consultation create: captured sessionId=34
| pre consultation message | `/api/patient/pre-consultations/{id}/messages` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation detail | `/api/patient/pre-consultations/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pre consultation triage | `/api/patient/pre-consultations/{id}/triage` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule create for visit | `/api/catalog/schedules` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule available: captured scheduleId=22
- schedule available: captured departmentId=1
- schedule available: captured doctorProfileId=1
| registration create REST | `/api/registrations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration create REST: captured registrationId=31
- registration create REST: captured chargeBillId=56
| registration bill pay | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| registrations list REST | `/api/registrations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| queue list | `/api/registrations/queue` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- queue list: captured queueTicketId=27
| rx queue call | `/api/registrations/queue/{ticketId}/call` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| rx queue accept | `/api/registrations/queue/{ticketId}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| rx visit case by registration | `/api/outpatient/visit-cases/by-registration` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- rx visit case by registration: captured visitCaseId=22
| prescription create REST | `/api/prescriptions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prescription create REST: captured prescriptionId=11
| prescription detail | `/api/prescriptions/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| prescriptions mine | `/api/prescriptions/mine` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| prescription compat list | `/api/prescription/list` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| prescription ai review REST | `/api/prescriptions/{id}/ai-review` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prescription ai review REST: captured aiReviewId=9
| prescription confirm | `/api/prescriptions/{id}/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prescription confirm: captured chargeBillId=57
| prescription charge bill pay | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pharmacy dispense orders lookup attempt 1 | `/api/pharmacy/dispense-orders` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- pharmacy dispense orders lookup: captured dispenseOrderId=5
| pharmacy queue alias | `/api/pharmacy/queue` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pharmacy queue status filter | `/api/pharmacy/dispense-orders?status=WAITING` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pharmacy dispense detail | `/api/pharmacy/dispense-orders/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pharmacy dispense mine | `/api/pharmacy/dispense-orders/mine` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pharmacy prepare | `/api/pharmacy/dispense-orders/{id}/prepare` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pharmacy dispense complete | `/api/pharmacy/dispense-orders/{id}/dispense` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pharmacy return request | `/api/pharmacy/dispense-orders/{id}/returns` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- pharmacy return request: captured returnId=1
| pharmacy returns list | `/api/pharmacy/dispense-orders/{id}/returns` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| pharmacy return complete endpoint | `/api/pharmacy/returns/{id}/complete` | LIVE_ASSERT_PASS expected_state_conflict HTTP_409 code=STATE_CONFLICT |
| prescription compat create | `/api/prescription/create` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prescription compat create: captured draftPrescriptionId=12
| prescription compat check | `/api/prescription/check` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| prescription withdraw branch confirm | `/api/prescriptions/{id}/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| prescription withdraw | `/api/prescriptions/{id}/withdraw` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- state: saved /root/work/deliverables/acceptance/remaining_api_state.env

## Result

LIVE_REMAINING_ASSERTION_PASS: all prescription-pharmacy steps returned successful business assertions.
