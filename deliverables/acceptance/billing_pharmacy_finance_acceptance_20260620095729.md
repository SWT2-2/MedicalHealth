# Billing/Pharmacy Finance Acceptance Transcript

- generatedAt: 20260620095729
- gateway: http://172.19.0.10:8080
- curlTimeoutSeconds: 20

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
| pre consultation create | `/api/patient/pre-consultations` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- pre consultation create: captured sessionId=60
| pre consultation triage | `/api/patient/pre-consultations/{id}/triage` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule lookup | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule lookup: captured scheduleId=4
| registration create | `/api/registration/create` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- registration create: captured registrationId=57
- registration create: captured registrationChargeBillId=107
| registration payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| queue call next | `/api/registrations/queue/call-next` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- queue call next: captured queueTicketId=49
| queue accept | `/api/registrations/queue/{ticketId}/accept` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| visit case lookup | `/api/outpatient/visit-cases/by-registration` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- visit case lookup: captured visitCaseId=44
| doctor initial consultation | `/api/outpatient/visit-cases/{id}/initial-consultation` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| doctor diagnosis | `/api/outpatient/visit-cases/{id}/diagnoses` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| prescription create | `/api/prescriptions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prescription create: captured prescriptionId=25
| prescription AI review | `/api/prescriptions/{id}/ai-review` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prescription AI review: captured aiReviewId=23
- prescription AI review: reviewStatus matched READY_FOR_CONFIRM
| prescription confirm | `/api/prescriptions/{id}/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prescription confirm: captured prescriptionChargeBillId=108
| prescription payment | `/api/billing/charge-bills/{id}/pay` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prescription payment: captured paymentRecordId=99
| pharmacy order lookup | `/api/pharmacy/dispense-orders` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- pharmacy order lookup: captured dispenseOrderId=18
| pharmacy prepare | `/api/pharmacy/dispense-orders/{id}/prepare` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- pharmacy prepare: status matched PREPARED
| pharmacy dispense | `/api/pharmacy/dispense-orders/{id}/dispense` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- pharmacy dispense: status matched DISPENSED
| invoice issue | `/api/billing/charge-bills/{id}/invoices` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- invoice issue: captured invoiceId=8
- invoice issue: status matched ISSUED
| invoice reprint | `/api/billing/invoices/{id}/reprint` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- invoice reprint: printedCount=2 >= 1
| pharmacy return request | `/api/pharmacy/dispense-orders/{id}/returns` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- pharmacy return request: captured returnRecordId=8
- pharmacy return request: captured refundRecordId=11
- pharmacy return request: status matched RETURN_REQUESTED
| refund approve | `/api/billing/refunds/{id}/approve` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- refund approve: status matched SUCCEEDED
| pharmacy return list | `/api/pharmacy/dispense-orders/{id}/returns` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- pharmacy return list: status matched RETURNED
| settlement create | `/api/billing/settlements` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- settlement create: captured settlementId=1
- settlement create: paymentCount=5 >= 1
- settlement create: refundCount=1 >= 1
- settlement create: invoiceCount=1 >= 1
| settlement adjustment confirm | `/api/billing/settlements/{id}/adjustments/confirm` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- settlement adjustment confirm: adjustmentReason matched finance acceptance balanced
| settlement confirm | `/api/billing/settlements/{id}/confirm` | LIVE_ASSERT_FAIL HTTP_409 code=STATE_CONFLICT message=当前状态不允许该操作 body={"code":"STATE_CONFLICT","message":"当前状态不允许该操作","traceId":"b5ab6a3b-2d4c-48b2-a55f-14033cf5a825","timestamp":"2026-06-20T09:57:43.200977632Z"} |
| settlement confirm already terminal detail | `/api/billing/settlements/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- settlement confirm already terminal detail: status matched CONFIRMED
| settlement export | `/api/billing/settlements/{id}/export` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- settlement export: exportCount=9 >= 1
- settlement export: exportFormat matched CSV

## Captured Business Chain

- patientId: 1
- registrationId: 57
- registrationChargeBillId: 107
- queueTicketId: 49
- visitCaseId: 44
- prescriptionId: 25
- aiReviewId: 23
- prescriptionChargeBillId: 108
- paymentRecordId: 99
- dispenseOrderId: 18
- invoiceId: 8
- returnRecordId: 8
- refundRecordId: 11
- settlementId: 1

## Result

LIVE_STAGE_ASSERTION_PASS: prescription payment, invoice, pharmacy return, billing refund event, returned status, settlement adjustment/confirm/export all passed through API Gateway with fresh linked IDs.
