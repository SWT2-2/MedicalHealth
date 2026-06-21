# Final PPT / Defense Outline

- generatedAt: 2026-06-20 12:24 UTC
- targetLength: 12-15 slides

## Slide Outline

1. Project title and positioning: smart outpatient workflow automation for teaching practice.
2. Requirement scope: roles, full outpatient journey, Spring AI, RAG, streaming, WebSocket, deployment, microservice boundary.
3. Architecture: Vue 3 frontend, Spring Cloud Gateway, domain services, MySQL, Redis, AI service, notification and ops services.
4. Service boundary and data ownership: auth, catalog, patient, registration, outpatient, medical-tech, treatment, prescription, pharmacy, billing, record, AI, notification, ops.
5. Core business flow: patient pre-consultation -> registration -> queue -> doctor -> orders -> payment -> medical-tech/treatment -> prescription -> pharmacy -> archive.
6. AI integration: Spring AI boundary, ChatClient, PromptTemplate, EmbeddingModel, VectorStore, provider adapter fallback.
7. Prompt/RAG design: knowledge import, chunks, embedding job, vector activation, RAG query and hit tracking.
8. Frontend design: role pages, Vue Router, Axios Gateway paths, Pinia state stores, offline fallback for defense.
9. Patient and doctor demo evidence: screenshots and linked IDs.
10. Medical-tech, pharmacy, cashier demo evidence: task, result, dispense, refund, invoice, settlement.
11. Admin, AI schedule, notification and ops evidence: catalog, permissions, RAG, AI schedule, WebSocket, ops targets.
12. Verification strategy: staged API Gateway acceptance, Spring AI acceptance, browser E2E, unit/build tests.
13. Exception and consistency boundaries: idempotency, outbox/inbox, refund terminal states, archive readiness, notification catch-up.
14. Deployment: fixed ports, Docker config isolation, low-memory JVM, staged startup instead of all services at once.
15. Summary: requirement completion, remaining production boundaries, future extensions.

## Speaker Notes

- Emphasize that AI never directly replaces medical staff confirmation.
- Explain that the latest pass evidence is report-driven, not inferred from isolated curl commands.
- Mention that backend acceptance used real HTTP through the API Gateway and chained real business IDs.
- Mention that frontend browser E2E links patient, doctor, medical-tech, cashier, pharmacy, admin, AI stream, and notification in one test.
- Explain simulated boundaries: payment, invoice, SMS, external model providers, and imaging model output.
