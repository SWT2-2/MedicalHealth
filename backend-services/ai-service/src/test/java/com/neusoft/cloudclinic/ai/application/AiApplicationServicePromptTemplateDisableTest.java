package com.neusoft.cloudclinic.ai.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateStatus;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateVersion;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateDisableRequest;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateResponse;
import com.neusoft.cloudclinic.ai.model.AiModelAdapter;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import com.neusoft.cloudclinic.ai.repository.AiStreamFragmentRepository;
import com.neusoft.cloudclinic.ai.repository.AiStreamSessionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateDefinitionRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateVersionRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.notification.NotificationPublishClient;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

/** DEF-005: disabling the only active prompt must validate and reactivate its replacement. */
class AiApplicationServicePromptTemplateDisableTest {

    private final AiInteractionRecordRepository recordRepository = mock(AiInteractionRecordRepository.class);
    private final PromptTemplateDefinitionRepository templateRepository =
            mock(PromptTemplateDefinitionRepository.class);
    private final PromptTemplateVersionRepository templateVersionRepository =
            mock(PromptTemplateVersionRepository.class);
    private final AiStreamSessionRepository streamSessionRepository = mock(AiStreamSessionRepository.class);
    private final AiStreamFragmentRepository streamFragmentRepository = mock(AiStreamFragmentRepository.class);
    private final KnowledgeApplicationService knowledgeApplicationService =
            mock(KnowledgeApplicationService.class);
    private final AiModelAdapter aiModelAdapter = mock(AiModelAdapter.class);
    private final AiOutboxEventPublisher outboxEventPublisher = mock(AiOutboxEventPublisher.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final NotificationPublishClient notificationPublishClient = mock(NotificationPublishClient.class);

    private final AiApplicationService service = buildService();

    private AiApplicationService buildService() {
        AiApplicationService value = new AiApplicationService(recordRepository, templateRepository,
                templateVersionRepository, streamSessionRepository, streamFragmentRepository,
                knowledgeApplicationService, aiModelAdapter, outboxEventPublisher, idempotencyService,
                new ObjectMapper(), new TransactionTemplate(mock(org.springframework.transaction.PlatformTransactionManager.class)),
                notificationPublishClient);
        doAnswer(invocation -> ((Supplier<?>) invocation.getArgument(5)).get())
                .when(idempotencyService)
                .execute(anyString(), anyString(), anyString(), any(), any(), any());
        return value;
    }

    @Test
    void disablingPublishedPromptValidatesAndActivatesReplacementInSameTransaction() {
        PromptTemplateDefinition target = template(10L, AiScenario.TRIAGE, "triage-v2", true);
        PromptTemplateVersion targetVersion = templateVersion(100L, 10L, AiScenario.TRIAGE, "triage-v2",
                PromptTemplateStatus.PUBLISHED, "target prompt body");
        PromptTemplateDefinition replacement = template(20L, AiScenario.TRIAGE, "triage-v1", false);
        PromptTemplateVersion replacementVersion = templateVersion(200L, 20L, AiScenario.TRIAGE, "triage-v1",
                PromptTemplateStatus.DRAFT, "replacement prompt body");
        when(templateRepository.findById(10L)).thenReturn(Optional.of(target));
        when(templateRepository.findById(20L)).thenReturn(Optional.of(replacement));
        when(templateVersionRepository.findByTemplateIdAndTemplateVersion(10L, "triage-v2"))
                .thenReturn(Optional.of(targetVersion));
        when(templateVersionRepository.findFirstByTemplateIdOrderByIdDesc(20L))
                .thenReturn(Optional.of(replacementVersion));
        when(templateVersionRepository.findByTemplateIdAndStatusOrderByIdDesc(20L, PromptTemplateStatus.PUBLISHED))
                .thenReturn(List.of());
        when(templateVersionRepository.findFirstByTemplateIdOrderByIdDesc(10L))
                .thenReturn(Optional.of(targetVersion));
        when(templateRepository.findByScenarioOrderByIdDesc(AiScenario.TRIAGE))
                .thenReturn(List.of(replacement, target));

        PromptTemplateResponse response = service.disablePromptTemplate(10L,
                new PromptTemplateDisableRequest("triage-v2", "替换旧版提示词", 20L), "idem-disable-1");

        assertThat(response.active()).isFalse();
        assertThat(target.isActive()).isFalse();
        assertThat(targetVersion.getStatus()).isEqualTo(PromptTemplateStatus.DISABLED);
        assertThat(replacement.isActive()).isTrue();
        assertThat(replacement.getTemplateVersion()).isEqualTo("triage-v1");
        assertThat(replacement.getTitle()).isEqualTo("replacement title");
        assertThat(replacement.getTemplateBody()).isEqualTo("replacement prompt body");
        assertThat(replacementVersion.getStatus()).isEqualTo(PromptTemplateStatus.PUBLISHED);
        assertThat(replacementVersion.getPublishedAt()).isNotNull();
    }

    @Test
    void disablingPublishedPromptRejectsMissingReplacementBeforeMutatingTarget() {
        PromptTemplateDefinition target = template(10L, AiScenario.TRIAGE, "triage-v2", true);
        PromptTemplateVersion targetVersion = templateVersion(100L, 10L, AiScenario.TRIAGE, "triage-v2",
                PromptTemplateStatus.PUBLISHED, "target prompt body");
        when(templateRepository.findById(10L)).thenReturn(Optional.of(target));
        when(templateRepository.findById(99L)).thenReturn(Optional.empty());
        when(templateVersionRepository.findByTemplateIdAndTemplateVersion(10L, "triage-v2"))
                .thenReturn(Optional.of(targetVersion));

        assertThatThrownBy(() -> service.disablePromptTemplate(10L,
                new PromptTemplateDisableRequest("triage-v2", "替换", 99L), "idem-disable-2"))
                .isInstanceOfSatisfying(BusinessException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        assertThat(target.isActive()).isTrue();
        assertThat(targetVersion.getStatus()).isEqualTo(PromptTemplateStatus.PUBLISHED);
    }

    private PromptTemplateDefinition template(Long id, AiScenario scenario, String version, boolean active) {
        PromptTemplateDefinition template = new PromptTemplateDefinition();
        ReflectionTestUtils.setField(template, "id", id);
        template.setScenario(scenario);
        template.setTemplateVersion(version);
        template.setTitle(id + " title");
        template.setTemplateBody(id + " prompt body");
        template.setActive(active);
        return template;
    }

    private PromptTemplateVersion templateVersion(Long id, Long templateId, AiScenario scenario, String version,
            PromptTemplateStatus status, String body) {
        PromptTemplateVersion value = new PromptTemplateVersion();
        ReflectionTestUtils.setField(value, "id", id);
        value.setTemplateId(templateId);
        value.setScenario(scenario);
        value.setTemplateVersion(version);
        value.setTitle("replacement title");
        value.setTemplateBody(body);
        value.setStatus(status);
        return value;
    }
}
