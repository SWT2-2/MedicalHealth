package com.neusoft.cloudclinic.ai.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.AiServiceApplication;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.AiStreamChunkRequest;
import com.neusoft.cloudclinic.ai.dto.AiStreamCreateRequest;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateDefinitionRepository;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.event.EventEnvelope;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.IdempotencyRecordRepository;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootTest(classes = AiServiceApplication.class, properties = {
        "spring.datasource.url=jdbc:h2:mem:ai-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=validate",
        "cloudclinic.ai.deepseek.enabled=false",
        "cloudclinic.ai.mock.enabled=true"
})
class AiServiceApplicationTest {

    @Autowired
    private PromptTemplateDefinitionRepository promptTemplateRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @Autowired
    private AiApplicationService aiApplicationService;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void contextLoadsWithAiAndCommonJpaRepositories() {
        EnableJpaRepositories repositories = AiServiceApplication.class.getAnnotation(EnableJpaRepositories.class);

        assertThat(outboxEventRepository).isNotNull();
        assertThat(repositories.value())
                .contains("com.neusoft.cloudclinic.ai.repository", "com.neusoft.cloudclinic.common.repository");
        assertThat(promptTemplateRepository.findFirstByScenarioAndActiveTrueOrderByIdDesc(AiScenario.TRIAGE))
                .isPresent()
                .get()
                .extracting("templateVersion")
                .isEqualTo("triage-v1");
    }

    @Test
    void finalStreamChunkPersistsAiStreamCompletedOutboxEvent() throws Exception {
        outboxEventRepository.deleteAll();
        var created = aiApplicationService.createStreamSession(new AiStreamCreateRequest(
                AiScenario.MEDICAL_RECORD_DRAFT, "VISIT", "80001", 1001L, 301L,
                Map.of("chiefComplaint", "咳嗽三天"), "MANUAL", null, null, null), "ai-stream-create-event-test");

        aiApplicationService.appendChunk(created.streamSessionNo(), new AiStreamChunkRequest("主诉：咳嗽三天。", false),
                "ai-stream-fragment-event-test-1");
        aiApplicationService.appendChunk(created.streamSessionNo(), new AiStreamChunkRequest("诊断：上呼吸道感染。", true),
                "trace-ai-stream-1", "ai-stream-fragment-event-test-2");

        assertThat(outboxEventRepository.findAll())
                .hasSize(1)
                .first()
                .extracting(OutboxEvent::getEventType)
                .isEqualTo("AiStreamCompletedEvent");
        OutboxEvent event = outboxEventRepository.findAll().get(0);
        EventEnvelope<Map<String, Object>> envelope = objectMapper.readValue(event.getPayloadJson(),
                new TypeReference<>() {
                });
        assertThat(envelope.getProducer()).isEqualTo("ai-service");
        assertThat(envelope.getTraceId()).isEqualTo("trace-ai-stream-1");
        assertThat(envelope.getBusinessType()).isEqualTo("VISIT");
        assertThat(envelope.getBusinessId()).isEqualTo("80001");
        assertThat(envelope.getIdempotencyKey()).isEqualTo("ai-stream-completed:" + created.streamSessionNo());
        assertThat(event.getTraceId()).isEqualTo("trace-ai-stream-1");
        assertThat(envelope.getPayload())
                .containsEntry("scene", "MEDICAL_RECORD_DRAFT")
                .containsEntry("businessId", "80001")
                .containsEntry("patientId", 1001)
                .containsEntry("operatorStaffId", 301)
                .containsEntry("traceId", "trace-ai-stream-1")
                .containsEntry("finalVersion", 1)
                .containsEntry("finalText", "主诉：咳嗽三天。诊断：上呼吸道感染。");
        assertThat(envelope.getPayload().get("checksum")).isNotNull();
        assertThat(aiApplicationService.streamFinalResult(created.streamSessionNo()).finalText())
                .isEqualTo("主诉：咳嗽三天。诊断：上呼吸道感染。");
    }

    @Test
    void streamSessionCreateIsIdempotentByKeyAndRequestHash() {
        idempotencyRecordRepository.deleteAll();
        AiStreamCreateRequest request = new AiStreamCreateRequest(AiScenario.TRIAGE,
                "VISIT", "81001", 1001L, 301L, Map.of("chiefComplaint", "发热"),
                "MANUAL", null, null, null);

        var first = aiApplicationService.createStreamSession(request, "ai-stream-idem-1");
        var replay = aiApplicationService.createStreamSession(request, "ai-stream-idem-1");

        assertThat(replay.streamSessionNo()).isEqualTo(first.streamSessionNo());
        assertThat(idempotencyRecordRepository.findByIdempotencyKey("ai-stream-idem-1"))
                .isPresent()
                .get()
                .extracting("action")
                .isEqualTo("AI_STREAM_CREATE");

        AiStreamCreateRequest conflicting = new AiStreamCreateRequest(AiScenario.TRIAGE,
                "VISIT", "81002", 1001L, 301L, Map.of("chiefComplaint", "头痛"),
                "MANUAL", null, null, null);
        assertThatThrownBy(() -> aiApplicationService.createStreamSession(conflicting, "ai-stream-idem-1"))
                .isInstanceOf(BusinessException.class);
    }
}
