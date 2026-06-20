package com.neusoft.cloudclinic.ai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.ai.application.AiApplicationService;
import com.neusoft.cloudclinic.ai.application.KnowledgeApplicationService;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateStatus;
import com.neusoft.cloudclinic.ai.dto.KnowledgeDocumentImportRequest;
import com.neusoft.cloudclinic.ai.dto.KnowledgeDocumentResponse;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateCreateRequest;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateResponse;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AiMaintenanceAuthorizationTest {

    private final AiApplicationService aiApplicationService = mock(AiApplicationService.class);
    private final KnowledgeApplicationService knowledgeApplicationService = mock(KnowledgeApplicationService.class);
    private final AiController aiController = new AiController(aiApplicationService);
    private final KnowledgeController knowledgeController = new KnowledgeController(knowledgeApplicationService);

    @Test
    void nonAdminCannotMaintainPromptTemplates() {
        assertThatThrownBy(() -> aiController.createPromptTemplate(doctorUser(), "prompt-key", promptRequest()))
                .isInstanceOf(BusinessException.class);

        verify(aiApplicationService, never()).createPromptTemplate(promptRequest(), "prompt-key");
    }

    @Test
    void adminCanMaintainPromptTemplates() {
        when(aiApplicationService.createPromptTemplate(promptRequest(), "prompt-key"))
                .thenReturn(promptResponse());

        var response = aiController.createPromptTemplate(adminUser(), "prompt-key", promptRequest());

        assertThat(response.getData().id()).isEqualTo(1L);
        verify(aiApplicationService).createPromptTemplate(promptRequest(), "prompt-key");
    }

    @Test
    void nonAdminCannotMaintainKnowledgeBase() {
        assertThatThrownBy(() -> knowledgeController.importDocument(doctorUser(), knowledgeRequest()))
                .isInstanceOf(BusinessException.class);

        verify(knowledgeApplicationService, never()).importDocument(knowledgeRequest());
    }

    @Test
    void adminCanMaintainKnowledgeBase() {
        when(knowledgeApplicationService.importDocument(knowledgeRequest()))
                .thenReturn(knowledgeResponse());

        var response = knowledgeController.importDocument(adminUser(), knowledgeRequest());

        assertThat(response.getData().id()).isEqualTo(1L);
        verify(knowledgeApplicationService).importDocument(knowledgeRequest());
    }

    private PromptTemplateCreateRequest promptRequest() {
        return new PromptTemplateCreateRequest(AiScenario.TRIAGE, "分诊 Prompt", List.of("chiefComplaint"),
                Map.of("type", "object"), List.of("医生审核"), "请基于主诉输出结构化分诊建议。", "admin edit");
    }

    private PromptTemplateResponse promptResponse() {
        return new PromptTemplateResponse(1L, AiScenario.TRIAGE, "v1", "分诊 Prompt", false,
                PromptTemplateStatus.DRAFT, null, "v1", "admin", null, "admin edit");
    }

    private KnowledgeDocumentImportRequest knowledgeRequest() {
        return new KnowledgeDocumentImportRequest("上呼吸道感染", AiScenario.TRIAGE, "MANUAL", "uri",
                "v1", List.of("咳嗽"), "上呼吸道感染通常表现为咳嗽、咽痛、低热。");
    }

    private KnowledgeDocumentResponse knowledgeResponse() {
        return new KnowledgeDocumentResponse(1L, "KD001", "上呼吸道感染", AiScenario.TRIAGE,
                "MANUAL", "uri", "v1", 1, List.of("咳嗽"), true, 1);
    }

    private CurrentUserInfo adminUser() {
        return new CurrentUserInfo(1L, "ADMIN", Set.of("ADMIN"), null,
                101L, 1L, null, "default", 1L, 1L);
    }

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(2L, "DOCTOR", Set.of("DOCTOR"), null,
                201L, 1L, 301L, "default", 1L, 1L);
    }
}
