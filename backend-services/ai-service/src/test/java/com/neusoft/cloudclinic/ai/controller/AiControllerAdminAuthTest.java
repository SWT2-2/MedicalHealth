package com.neusoft.cloudclinic.ai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.neusoft.cloudclinic.ai.application.AiApplicationService;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateResponse;
import com.neusoft.cloudclinic.ai.dto.PromptTemplateVersionResponse;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

class AiControllerAdminAuthTest {

    private final AiApplicationService aiApplicationService = mock(AiApplicationService.class);
    private final AiController controller = new AiController(aiApplicationService);

    @Test
    void promptTemplateReadEndpointsRejectPatientDoctorAndAnonymous() {
        for (CurrentUserInfo currentUser : Arrays.asList(user("PATIENT"), user("DOCTOR"), null)) {
            assertForbidden(() -> controller.promptTemplates(currentUser),
                    "only administrators can maintain AI prompt templates");
            assertForbidden(() -> controller.promptTemplateVersions(currentUser, 1L, null),
                    "only administrators can maintain AI prompt templates");
        }
        verifyNoInteractions(aiApplicationService);
    }

    @Test
    void promptTemplateReadEndpointsAllowAdminAndRoot() {
        when(aiApplicationService.promptTemplates()).thenReturn(List.of());
        when(aiApplicationService.promptTemplateVersions(1L, null)).thenReturn(List.of());
        for (CurrentUserInfo currentUser : List.of(user("ADMIN"), user("ROOT"))) {
            Result<List<PromptTemplateResponse>> templates = controller.promptTemplates(currentUser);
            assertThat(templates.getCode()).isEqualTo("SUCCESS");
            assertThat(templates.getData()).isEqualTo(List.of());
            Result<List<PromptTemplateVersionResponse>> versions =
                    controller.promptTemplateVersions(currentUser, 1L, null);
            assertThat(versions.getCode()).isEqualTo("SUCCESS");
            assertThat(versions.getData()).isEqualTo(List.of());
        }
        verify(aiApplicationService, times(2)).promptTemplates();
        verify(aiApplicationService, times(2)).promptTemplateVersions(1L, null);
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
