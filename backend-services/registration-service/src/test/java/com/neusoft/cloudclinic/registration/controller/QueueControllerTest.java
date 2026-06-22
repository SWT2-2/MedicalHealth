package com.neusoft.cloudclinic.registration.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.registration.application.RegistrationApplicationService;
import com.neusoft.cloudclinic.registration.domain.QueueTicketStatus;
import com.neusoft.cloudclinic.registration.dto.QueueTicketResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.MethodParameter;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@WebMvcTest(QueueController.class)
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {
        QueueController.class,
        QueueControllerTest.CurrentUserResolverConfig.class
})
class QueueControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private RegistrationApplicationService registrationApplicationService;

    @Test
    void listBindsCurrentUser() throws Exception {
        LocalDate date = LocalDate.of(2026, 6, 17);
        when(registrationApplicationService.listQueue(CurrentUserResolverConfig.DOCTOR_USER, 21L, date))
                .thenReturn(List.of(ticket(QueueTicketStatus.WAITING)));

        mockMvc.perform(get("/api/registrations/queue?doctorProfileId=21&appointmentDate=2026-06-17")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-queue"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(901));

        verify(registrationApplicationService).listQueue(CurrentUserResolverConfig.DOCTOR_USER, 21L, date);
    }

    @Test
    void listAllowsDoctorProfileIdToBeResolvedByService() throws Exception {
        when(registrationApplicationService.listQueue(CurrentUserResolverConfig.DOCTOR_USER, null, null))
                .thenReturn(List.of(ticket(QueueTicketStatus.WAITING)));

        mockMvc.perform(get("/api/registrations/queue")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-queue"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(901));

        verify(registrationApplicationService).listQueue(CurrentUserResolverConfig.DOCTOR_USER, null, null);
    }

    @Test
    void callNextBindsCurrentUser() throws Exception {
        LocalDate date = LocalDate.of(2026, 6, 17);
        when(registrationApplicationService.callNext(CurrentUserResolverConfig.DOCTOR_USER, 21L, date, "idem-queue"))
                .thenReturn(ticket(QueueTicketStatus.CALLED));

        mockMvc.perform(post("/api/registrations/queue/call-next?doctorProfileId=21&appointmentDate=2026-06-17")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-queue"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CALLED"));

        verify(registrationApplicationService).callNext(CurrentUserResolverConfig.DOCTOR_USER, 21L, date, "idem-queue");
    }

    @Test
    void callNextAllowsDoctorProfileIdToBeResolvedByService() throws Exception {
        when(registrationApplicationService.callNext(CurrentUserResolverConfig.DOCTOR_USER, null, null, "idem-queue"))
                .thenReturn(ticket(QueueTicketStatus.CALLED));

        mockMvc.perform(post("/api/registrations/queue/call-next")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-queue"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CALLED"));

        verify(registrationApplicationService).callNext(CurrentUserResolverConfig.DOCTOR_USER, null, null, "idem-queue");
    }

    @Test
    void ticketActionsBindCurrentUser() throws Exception {
        when(registrationApplicationService.call(CurrentUserResolverConfig.DOCTOR_USER, 901L, "idem-queue"))
                .thenReturn(ticket(QueueTicketStatus.CALLED));
        when(registrationApplicationService.skip(CurrentUserResolverConfig.DOCTOR_USER, 901L, "idem-queue"))
                .thenReturn(ticket(QueueTicketStatus.SKIPPED));
        when(registrationApplicationService.recall(CurrentUserResolverConfig.DOCTOR_USER, 901L, "idem-queue"))
                .thenReturn(ticket(QueueTicketStatus.CALLED));
        when(registrationApplicationService.accept(CurrentUserResolverConfig.DOCTOR_USER, 901L, "idem-queue"))
                .thenReturn(ticket(QueueTicketStatus.IN_CONSULTATION));
        when(registrationApplicationService.complete(CurrentUserResolverConfig.DOCTOR_USER, 901L, "idem-queue"))
                .thenReturn(ticket(QueueTicketStatus.DONE));

        mockMvc.perform(post("/api/registrations/queue/901/call")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-queue"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CALLED"));
        mockMvc.perform(post("/api/registrations/queue/901/skip")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-queue"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SKIPPED"));
        mockMvc.perform(post("/api/registrations/queue/901/recall")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-queue"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CALLED"));
        mockMvc.perform(post("/api/registrations/queue/901/accept")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-queue"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_CONSULTATION"));
        mockMvc.perform(post("/api/registrations/queue/901/complete")
                        .header("Authorization", CurrentUserResolverConfig.DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-queue"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DONE"));

        verify(registrationApplicationService).call(CurrentUserResolverConfig.DOCTOR_USER, 901L, "idem-queue");
        verify(registrationApplicationService).skip(CurrentUserResolverConfig.DOCTOR_USER, 901L, "idem-queue");
        verify(registrationApplicationService).recall(CurrentUserResolverConfig.DOCTOR_USER, 901L, "idem-queue");
        verify(registrationApplicationService).accept(CurrentUserResolverConfig.DOCTOR_USER, 901L, "idem-queue");
        verify(registrationApplicationService).complete(CurrentUserResolverConfig.DOCTOR_USER, 901L, "idem-queue");
    }

    private QueueTicketResponse ticket(QueueTicketStatus status) {
        return new QueueTicketResponse(901L, 11L, 501L, 12L, 21L,
                LocalDate.of(2026, 6, 17), 1, status, 1L);
    }

    @TestConfiguration
    static class CurrentUserResolverConfig implements WebMvcConfigurer {
        static final String DOCTOR_TOKEN = "Bearer doctor-token";
        static final CurrentUserInfo DOCTOR_USER = new CurrentUserInfo(
                2L, "DOCTOR", Set.of("DOCTOR"), null, 301L, 12L, 21L, "default", 0L, 0L);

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
                    if (request != null && DOCTOR_TOKEN.equals(request.getHeader("Authorization"))) {
                        return DOCTOR_USER;
                    }
                    return null;
                }
            });
        }
    }
}
