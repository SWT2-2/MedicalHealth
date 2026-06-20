# Remaining Public API Acceptance Transcript

- generatedAt: 20260620054201
- stage: billing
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
- state: loaded /root/work/deliverables/acceptance/remaining_api_state.env
| billing charge bills list | `/api/billing/charge-bills` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing charge bill detail | `/api/billing/charge-bills/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing invoice issue | `/api/billing/charge-bills/{id}/invoices` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- billing invoice issue: captured invoiceId=1
| billing invoice list | `/api/billing/charge-bills/{id}/invoices` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing invoice reprint | `/api/billing/invoices/{id}/reprint` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing-refund-approve pre consultation create | `/api/patient/pre-consultations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- billing-refund-approve pre consultation create: captured sessionId=29
| billing-refund-approve schedule available | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- billing-refund-approve schedule available: captured scheduleId=1
| billing-refund-approve registration create | `/api/registrations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- billing-refund-approve registration create: captured chargeBillId=48
| billing-refund-approve bill pay | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing refund apply approve branch | `/api/billing/charge-bills/{id}/refunds` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing refund list approve branch | `/api/billing/charge-bills/{id}/refunds` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing refund approve | `/api/billing/refunds/{id}/approve` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing-refund-reject pre consultation create | `/api/patient/pre-consultations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- billing-refund-reject pre consultation create: captured sessionId=30
| billing-refund-reject schedule available | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- billing-refund-reject schedule available: captured scheduleId=1
| billing-refund-reject registration create | `/api/registrations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- billing-refund-reject registration create: captured chargeBillId=49
| billing-refund-reject bill pay | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing refund apply reject branch | `/api/billing/charge-bills/{id}/refunds` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing refund reject | `/api/billing/refunds/{id}/reject` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing-refund-failed pre consultation create | `/api/patient/pre-consultations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- billing-refund-failed pre consultation create: captured sessionId=31
| billing-refund-failed schedule available | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- billing-refund-failed schedule available: captured scheduleId=1
| billing-refund-failed registration create | `/api/registrations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- billing-refund-failed registration create: captured chargeBillId=50
| billing-refund-failed bill pay | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing refund apply failed branch | `/api/billing/charge-bills/{id}/refunds` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing refund approve simulated failure | `/api/billing/refunds/{id}/approve` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing refund manual close | `/api/billing/refunds/{id}/manual-close` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing settlement create | `/api/billing/settlements` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- billing settlement create: captured settlementId=1
| billing settlement detail | `/api/billing/settlements/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing settlement adjustment confirm | `/api/billing/settlements/{id}/adjustments/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing settlement confirm | `/api/billing/settlements/{id}/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| billing settlement export | `/api/billing/settlements/{id}/export` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- state: saved /root/work/deliverables/acceptance/remaining_api_state.env

## Result

LIVE_REMAINING_ASSERTION_PASS: all billing steps returned successful business assertions.
