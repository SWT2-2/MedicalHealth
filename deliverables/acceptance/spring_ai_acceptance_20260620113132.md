# Spring AI Acceptance Transcript

- generatedAt: 20260620113132
- gateway: http://172.19.0.5:8080
- dependencyTree: deliverables/acceptance/gap01_spring_ai_dependency_tree.txt

| Step | Endpoint/File | Result |
|------|---------------|--------|
| dependency spring-ai-client-chat | `/root/work/deliverables/acceptance/gap01_spring_ai_dependency_tree.txt` | LIVE_ASSERT_PASS found=spring-ai-client-chat |
| dependency spring-ai-model | `/root/work/deliverables/acceptance/gap01_spring_ai_dependency_tree.txt` | LIVE_ASSERT_PASS found=spring-ai-model |
| dependency spring-ai-vector-store | `/root/work/deliverables/acceptance/gap01_spring_ai_dependency_tree.txt` | LIVE_ASSERT_PASS found=spring-ai-vector-store |
| source ChatClient boundary | `/root/work/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/model/SpringAiBoundary.java` | LIVE_ASSERT_PASS found=org.springframework.ai.chat.client.ChatClient |
| source PromptTemplate boundary | `/root/work/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/model/SpringAiBoundary.java` | LIVE_ASSERT_PASS found=org.springframework.ai.chat.prompt.PromptTemplate |
| source EmbeddingModel boundary | `/root/work/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/model/SpringAiBoundary.java` | LIVE_ASSERT_PASS found=org.springframework.ai.embedding.EmbeddingModel |
| source VectorStore boundary | `/root/work/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/model/SpringAiBoundary.java` | LIVE_ASSERT_PASS found=org.springframework.ai.vectorstore.VectorStore |
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| admin login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- admin login: captured accessToken=eyJhbGciOiJIUzM4NCJ9.eyJpc3MiOiJjbG91ZGNsaW5pYyIsImlhdCI6MTc4MTk1NTA5MywiZXhwIjoxNzgxOTU2ODkzLCJhY2NvdW50SWQiOjEwMDAwMSw
| prompt create | `/api/ai/prompt-templates` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- prompt create: captured templateId=25
- prompt create: captured version=triage-v12
| prompt publish | `/api/ai/prompt-templates/{id}/publish` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| ai scene invoke | `/api/ai/scenes/invoke` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai scene invoke: captured aiRecordId=51
- ai scene invoke: captured springAiBoundary.adapter=MockAiModelAdapter
- ai scene invoke: provider contains spring-ai
- ai scene invoke: chatClient contains Spring AI ChatClient
- ai scene invoke: promptTemplate contains PromptTemplate
- ai scene invoke: embeddingModel contains Spring AI EmbeddingModel
- ai scene invoke: vectorStore contains Spring AI VectorStore
| ai record detail | `/api/ai/records/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai record detail: captured springAiBoundary.adapter=MockAiModelAdapter

LIVE_STAGE_ASSERTION_PASS: Spring AI dependencies, adapter boundary, prompt rendering, scene invocation, metadata persistence and record detail passed through API Gateway.
