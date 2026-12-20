package com.neusoft.cloudclinic.notification.controller;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.notification.application.NotificationApplicationService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** DEF-011: a null element in notificationIds must be rejected as 400 instead of NPE/500. */
@WebMvcTest(NotificationController.class)
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {
        NotificationController.class,
        GlobalExceptionHandler.class,
        NotificationControllerValidationTest.CurrentUserResolverConfig.class
})
class NotificationControllerValidationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private NotificationApplicationService notificationApplicationService;

    @Test
    void nullNotificationIdIsRejectedWithValidationFailed() throws Exception {
        mockMvc.perform(patch("/api/notifications/read")
                        .header("Idempotency-Key", "idem-null-element")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notificationIds\":[null]}"))
                .andDo(print())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("notificationIds")));

        verifyNoInteractions(notificationApplicationService);
    }

    @TestConfiguration
    static class CurrentUserResolverConfig implements WebMvcConfigurer {

        @Override
        public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
            resolvers.add(new HandlerMethodArgumentResolver() {
                @Override
                public boolean supportsParameter(MethodParameter parameter) {
                    return parameter.hasParameterAnnotation(CurrentUser.class)
                            && parameter.getParameterType().equals(CurrentUserInfo.class);
                }

                @Override
                public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                        NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                    HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
                    if (request == null) {
                        return null;
                    }
                    return new CurrentUserInfo(1L, "DOCTOR", Set.of("DOCTOR"), null, 10L, 20L, 30L,
                            "default", 0L, 0L);
                }
            });
        }
    }
}
