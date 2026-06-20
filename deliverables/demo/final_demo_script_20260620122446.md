# Final Demo Script

- generatedAt: 2026-06-20 12:24 UTC
- targetDuration: 10-12 minutes
- frontendUrl: `http://localhost:15173`
- gatewayUrl: `http://localhost:18080`

## Before Recording

1. Confirm MySQL and Redis are healthy.
2. Start only the service stage needed for the live API segment, or use the frontend browser E2E evidence package for UI playback.
3. Keep the fixed environment:

```bash
export DOCKER_CONFIG=/tmp/cloudclinic-docker-config
export MYSQL_PORT=13306
export REDIS_PORT=16379
export API_GATEWAY_PORT=18080
export FRONTEND_PORT=15173
export VITE_API_BASE_URL=http://localhost:18080
export JAVA_OPTS='-Xms32m -Xmx144m -XX:MaxMetaspaceSize=112m -XX:ReservedCodeCacheSize=32m -Xss256k -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError'
```

## Storyline

1. Open `http://localhost:15173` and introduce the platform boundary: Gateway, 14 application services, Vue frontend, Spring AI, RAG, notifications, and ops.
2. Enter the patient page. Run AI pre-consultation, show `patientId`, `sessionId`, triage `aiRecordId`, recommended department, and recommended doctor.
3. Run registration and payment. Point out `registrationId`, `chargeBillId`, and `queueTicketId`.
4. Switch to the doctor page. Call and accept the patient, then show `visitCaseId`.
5. Generate the clinical plan. Explain that AI suggestions are persisted as auditable records and doctors must confirm orders.
6. Create prescription and archive the record. Show `prescriptionId`, `aiReviewId`, `medicalRecordId`, and `ARCHIVED`.
7. Switch to medical-tech. Execute task lifecycle, AI preliminary report, image analysis review, and final result.
8. Switch to cashier. Show charge bill payment, invoice issue/reprint count, refund approve/reject/manual-close boundary, settlement confirm, and CSV export state.
9. Switch to pharmacy. Show paid prescription queue, prepare/dispense, return request, return completion, and refund record.
10. Switch to admin. Show catalog maintenance, permission count, knowledge import, embedding job, vector index, `ragHit=true`, AI schedule `APPLIED`, and ops target aggregation.
11. Open the workspace AI stream panel. Paste the linked business IDs from the journey and generate stream output; highlight the RAG hit.
12. Open notification center. Show WebSocket state, `/api/notifications/pull`, notification rows, and mark-read action.
13. Close with evidence:
    - staged live Gateway pass: `deliverables/acceptance/system_staged_acceptance_20260620130714.md`
    - Spring AI pass: `deliverables/acceptance/spring_ai_acceptance_20260620113132.md`
    - browser E2E pass: `deliverables/frontend/gap09_full_browser_e2e_acceptance_20260620122249.md`

## Recovery Notes

- If the local full stack is resource constrained, use staged service startup for API evidence and the Playwright HTML report for UI evidence.
- `Exited (137)` application containers after a stage are expected when services are stopped to release memory; verify the latest report result before interpreting container exit status.
- External payment, SMS, and model providers are simulated by design; the system demonstrates state boundaries and integration points.
