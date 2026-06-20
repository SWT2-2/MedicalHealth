package com.neusoft.cloudclinic.medicalrecord.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.neusoft.cloudclinic.common.domain.InboxStatus;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecord;
import com.neusoft.cloudclinic.medicalrecord.domain.MedicalRecordStatus;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.repository.IdempotencyRecordRepository;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.medicalrecord.MedicalRecordServiceApplication;
import com.neusoft.cloudclinic.medicalrecord.dto.AiStreamCompletedEventRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveCaseRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.ArchiveChecklistRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.MedicalRecordContentRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.SaveMedicalRecordRequest;
import com.neusoft.cloudclinic.medicalrecord.dto.UpdateArchiveReadinessRequest;
import com.neusoft.cloudclinic.medicalrecord.repository.CaseArchiveReadinessRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.CaseArchiveRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.MedicalRecordDraftRepository;
import com.neusoft.cloudclinic.medicalrecord.repository.MedicalRecordRepository;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootTest(classes = MedicalRecordServiceApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:medicalrecord-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=validate"
})
class MedicalRecordServiceApplicationTest {

    @Autowired
    private MedicalRecordOutboxEventPublisher outboxEventPublisher;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private InboxEventRepository inboxEventRepository;

    @Autowired
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @Autowired
    private MedicalRecordDraftRepository draftRepository;

    @Autowired
    private MedicalRecordRepository recordRepository;

    @Autowired
    private CaseArchiveRepository archiveRepository;

    @Autowired
    private CaseArchiveReadinessRepository readinessRepository;

    @Autowired
    private MedicalRecordApplicationService medicalRecordApplicationService;

    @Autowired
    private ServiceTokenProvider serviceTokenProvider;

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void contextLoadsWithMedicalRecordAndCommonJpaRepositories() {
        EnableJpaRepositories repositories = MedicalRecordServiceApplication.class
                .getAnnotation(EnableJpaRepositories.class);

        assertThat(outboxEventPublisher).isNotNull();
        assertThat(outboxEventRepository).isNotNull();
        assertThat(repositories.value())
                .contains("com.neusoft.cloudclinic.medicalrecord.repository",
                        "com.neusoft.cloudclinic.common.repository");
    }

    @Test
    void aiStreamCompletedEventWritesDraftAndInboxWithRealJpaRepositories() {
        inboxEventRepository.deleteAll();
        draftRepository.deleteAll();

        var response = medicalRecordApplicationService.applyAiStreamCompleted(new AiStreamCompletedEventRequest(
                "evt-medical-record-ai-1", "AiStreamCompletedEvent", "ai-service", "trace-1",
                "VISIT", "80001", 0, "ai-stream-completed:AIS0001", "MEDICAL_RECORD_DRAFT",
                1L, "AIR0001", 2L, "AIS0001", 1001L, 301L,
                "主诉：咳嗽三天。诊断：上呼吸道感染。",
                Map.of("chiefComplaint", "咳嗽三天", "presentIllness", "咳嗽伴低热",
                        "diagnosis", "上呼吸道感染"),
                true, false, Map.of("provider", "ai-service-test-provider")));

        assertThat(response.id()).isNotNull();
        assertThat(response.status().name()).isEqualTo("READY");
        assertThat(response.aiRecordId()).isEqualTo("AIR0001");
        assertThat(response.aiStreamSessionId()).isEqualTo("AIS0001");
        assertThat(response.diagnosis()).isEqualTo("上呼吸道感染");
        assertThat(inboxEventRepository.findByEventId("evt-medical-record-ai-1"))
                .isPresent()
                .get()
                .satisfies(inbox -> {
                    assertThat(inbox.getHandlerName()).isEqualTo("medical-record.ai-stream-completed");
                    assertThat(inbox.getStatus()).isEqualTo(InboxStatus.PROCESSED);
                    assertThat(inbox.getProcessedAt()).isNotNull();
                });

        var duplicate = medicalRecordApplicationService.applyAiStreamCompleted(new AiStreamCompletedEventRequest(
                "evt-medical-record-ai-1", "AiStreamCompletedEvent", "ai-service", "trace-1",
                "VISIT", "80001", 0, "ai-stream-completed:AIS0001", "MEDICAL_RECORD_DRAFT",
                1L, "AIR0001", 2L, "AIS0001", 1001L, 301L,
                "重复事件不应重写", Map.of("diagnosis", "不应覆盖"), true, false, Map.of()));

        assertThat(duplicate.id()).isEqualTo(response.id());
        assertThat(draftRepository.findById(response.id()).orElseThrow().getDiagnosis()).isEqualTo("上呼吸道感染");
        assertThat(inboxEventRepository.findAll()).hasSize(1);
    }

    @Test
    void archiveCheckUsesRealReadinessFactsAndMissingFactsBlockByDefault() {
        archiveRepository.deleteAll();
        readinessRepository.deleteAll();
        recordRepository.findByVisitCaseId(91001L).ifPresent(recordRepository::delete);
        MedicalRecord record = saveConfirmedRecord(91001L);

        var missingFacts = medicalRecordApplicationService.checkArchive(staffUser(), 91001L,
                new ArchiveChecklistRequest(true, false, true, true, true, false, false, false));
        assertThat(missingFacts.blocking()).extracting("code")
                .contains("UNPAID", "REFUND_IN_PROGRESS", "RESULT_NOT_COMPLETED", "DISPENSE_NOT_COMPLETED");

        medicalRecordApplicationService.updateArchiveReadiness(new UpdateArchiveReadinessRequest(
                91001L, true, false, true, true, true, Map.of("paymentEvent", "evt-payment-91001")));
        var ready = medicalRecordApplicationService.checkArchive(staffUser(), 91001L,
                new ArchiveChecklistRequest(false, true, false, false, false, true, true, true));
        assertThat(ready.blocking()).isEmpty();
        assertThat(ready.warnings()).extracting("code")
                .containsExactlyInAnyOrder("NOTIFICATION_FAILED", "AI_DEGRADED", "RAG_MISSED");

        var archived = medicalRecordApplicationService.archive(staffUser(), new ArchiveCaseRequest(91001L,
                new ArchiveChecklistRequest(false, true, false, false, false, false, false, false)),
                "case-archive-91001");
        assertThat(archived.blocking()).isEmpty();
        assertThat(recordRepository.findById(record.getId()).orElseThrow().getStatus())
                .isEqualTo(MedicalRecordStatus.ARCHIVED);
    }

    @Test
    void internalArchiveReadinessEndpointRequiresServiceTokenAndPersistsFacts() {
        readinessRepository.deleteAll();
        HttpHeaders missingHeaders = new HttpHeaders();
        missingHeaders.setContentType(MediaType.APPLICATION_JSON);
        missingHeaders.setBearerAuth("");

        var missingToken = restTemplate.postForEntity("/api/internal/medical-record/archive-readiness",
                new HttpEntity<>("""
                        {"visitCaseId":92001,"paymentCompleted":true}
                        """, missingHeaders), String.class);
        assertThat(missingToken.getBody()).contains("SERVICE_AUTH_REQUIRED");

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Trace-Id", "trace-archive-92001");
        headers.setBearerAuth(serviceTokenProvider.generateToken("billing-service", "medical-record-service",
                "medical-record.archive-readiness.write", "trace-archive-92001", "default"));

        var response = restTemplate.postForEntity("/api/internal/medical-record/archive-readiness",
                new HttpEntity<>("""
                        {
                          "visitCaseId": 92001,
                          "paymentCompleted": true,
                          "refundInProgress": false,
                          "medicalTechResultCompleted": true,
                          "treatmentCompleted": true,
                          "dispenseCompleted": true,
                          "sourceSnapshot": {"producer": "billing-service", "eventId": "evt-92001"}
                        }
                        """, headers), String.class);

        assertThat(response.getBody()).contains("SUCCESS");
        var readiness = readinessRepository.findByVisitCaseId(92001L).orElseThrow();
        assertThat(readiness.getPaymentCompleted()).isTrue();
        assertThat(readiness.getRefundInProgress()).isFalse();
        assertThat(readiness.getSourceSnapshot()).contains("evt-92001");
    }

    private MedicalRecord saveConfirmedRecord(Long visitCaseId) {
        var response = medicalRecordApplicationService.saveConfirmed(staffUser(), new SaveMedicalRecordRequest(
                null, visitCaseId, 1001L, "陈晓", 301L, 12L,
                new MedicalRecordContentRequest("咳嗽三天", "咳嗽伴低热", "无特殊既往史",
                        "咽部充血", "血常规轻度异常", "已完成处置",
                        "上呼吸道感染", "按医嘱治疗")), "medical-record-save-" + visitCaseId);
        return recordRepository.findById(response.id()).orElseThrow();
    }

    @Test
    void saveConfirmedIsIdempotentWithResponseSnapshot() {
        recordRepository.findByVisitCaseId(93001L).ifPresent(recordRepository::delete);
        idempotencyRecordRepository.deleteAll();
        SaveMedicalRecordRequest request = new SaveMedicalRecordRequest(null, 93001L, 1001L, "陈晓", 301L, 12L,
                new MedicalRecordContentRequest("咳嗽三天", "咳嗽伴低热", "无特殊既往史",
                        "咽部充血", "血常规轻度异常", "已完成处置",
                        "上呼吸道感染", "按医嘱治疗"));

        var first = medicalRecordApplicationService.saveConfirmed(staffUser(), request, "medical-record-save-idem-1");
        var replay = medicalRecordApplicationService.saveConfirmed(staffUser(), request, "medical-record-save-idem-1");

        assertThat(replay.id()).isEqualTo(first.id());
        assertThat(idempotencyRecordRepository.findByIdempotencyKey("medical-record-save-idem-1"))
                .isPresent()
                .get()
                .extracting("action")
                .isEqualTo("MEDICAL_RECORD_SAVE");
    }

    private CurrentUserInfo staffUser() {
        return new CurrentUserInfo(2L, "DOCTOR", Set.of("DOCTOR"), null,
                301L, 12L, 21L, "default", 1L, 1L);
    }
}
