package com.neusoft.cloudclinic.ai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.ai.application.KnowledgeApplicationService;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.EmbeddingJobResponse;
import com.neusoft.cloudclinic.ai.dto.KnowledgeChunkResponse;
import com.neusoft.cloudclinic.ai.dto.KnowledgeDocumentResponse;
import com.neusoft.cloudclinic.ai.dto.RagQueryRequest;
import com.neusoft.cloudclinic.ai.dto.RagQueryResponse;
import com.neusoft.cloudclinic.ai.dto.VectorIndexMetadataResponse;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

class KnowledgeControllerAdminAuthTest {

    private final KnowledgeApplicationService knowledgeApplicationService = mock(KnowledgeApplicationService.class);
    private final KnowledgeController controller = new KnowledgeController(knowledgeApplicationService);
    private final RagQueryRequest queryRequest = new RagQueryRequest(AiScenario.TRIAGE, "fever", 3);

    @Test
    void knowledgeReadAndQueryEndpointsRejectPatientDoctorAndAnonymous() {
        for (CurrentUserInfo currentUser : Arrays.asList(user("PATIENT"), user("DOCTOR"), null)) {
            assertForbidden(() -> controller.documents(currentUser, AiScenario.TRIAGE, "guide"),
                    "only administrators can maintain the AI knowledge base");
            assertForbidden(() -> controller.document(currentUser, 10L),
                    "only administrators can maintain the AI knowledge base");
            assertForbidden(() -> controller.chunks(currentUser, 10L),
                    "only administrators can maintain the AI knowledge base");
            assertForbidden(() -> controller.embeddingJob(currentUser, "EJ-1"),
                    "only administrators can maintain the AI knowledge base");
            assertForbidden(() -> controller.vectorIndexes(currentUser),
                    "only administrators can maintain the AI knowledge base");
            assertForbidden(() -> controller.query(currentUser, queryRequest),
                    "only administrators can maintain the AI knowledge base");
        }
        verifyNoInteractions(knowledgeApplicationService);
    }

    @Test
    void knowledgeReadAndQueryEndpointsAllowAdminAndRoot() {
        when(knowledgeApplicationService.documents(AiScenario.TRIAGE, "guide"))
                .thenReturn(List.<KnowledgeDocumentResponse>of());
        when(knowledgeApplicationService.document(10L)).thenReturn(null);
        when(knowledgeApplicationService.chunks(10L)).thenReturn(List.<KnowledgeChunkResponse>of());
        when(knowledgeApplicationService.embeddingJob("EJ-1")).thenReturn(null);
        when(knowledgeApplicationService.vectorIndexes()).thenReturn(List.<VectorIndexMetadataResponse>of());
        when(knowledgeApplicationService.query(queryRequest))
                .thenReturn(new RagQueryResponse(AiScenario.TRIAGE, "fever", false, List.of(), List.of(), Map.of()));
        for (CurrentUserInfo currentUser : List.of(user("ADMIN"), user("ROOT"))) {
            assertThat(controller.documents(currentUser, AiScenario.TRIAGE, "guide").getCode())
                    .isEqualTo("SUCCESS");
            assertThat(controller.document(currentUser, 10L).getCode()).isEqualTo("SUCCESS");
            assertThat(controller.chunks(currentUser, 10L).getCode()).isEqualTo("SUCCESS");
            assertThat(controller.embeddingJob(currentUser, "EJ-1").getCode()).isEqualTo("SUCCESS");
            assertThat(controller.vectorIndexes(currentUser).getCode()).isEqualTo("SUCCESS");
            assertThat(controller.query(currentUser, queryRequest).getCode()).isEqualTo("SUCCESS");
        }
        verify(knowledgeApplicationService, times(2)).documents(AiScenario.TRIAGE, "guide");
        verify(knowledgeApplicationService, times(2)).document(10L);
        verify(knowledgeApplicationService, times(2)).chunks(10L);
        verify(knowledgeApplicationService, times(2)).embeddingJob("EJ-1");
        verify(knowledgeApplicationService, times(2)).vectorIndexes();
        verify(knowledgeApplicationService, times(2)).query(queryRequest);
    }

    private void assertForbidden(ThrowingCallable callable, String expectedMessage) {
        assertThatThrownBy(callable)
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
                    assertThat(ex.getErrorCode().httpStatus().value()).isEqualTo(403);
                    assertThat(ex.getDetailMessage()).isEqualTo(expectedMessage);
                });
    }

    private CurrentUserInfo user(String role) {
        return new CurrentUserInfo(1L, role, Set.of(role), null, null, null, null, "default", 1L, 1L);
    }
}
