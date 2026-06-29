package com.neusoft.cloudclinic.outpatient.infrastructure.registration;

import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.outpatient.dto.CompleteRegistrationVisitCommand;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class RegistrationServiceClient {

    private static final Logger log = LoggerFactory.getLogger(RegistrationServiceClient.class);
    private static final String CALLER_SERVICE = "outpatient-service";
    private static final String TARGET_SERVICE = "registration-service";
    private static final String SCOPE = "registration.visit.complete";

    private final RestClient registrationRestClient;
    private final ServiceTokenProvider serviceTokenProvider;

    public RegistrationServiceClient(@Qualifier("registrationRestClient") RestClient registrationRestClient,
            ServiceTokenProvider serviceTokenProvider) {
        this.registrationRestClient = registrationRestClient;
        this.serviceTokenProvider = serviceTokenProvider;
    }

    public boolean completeVisit(CompleteRegistrationVisitCommand command) {
        String traceId = command.traceId() == null || command.traceId().isBlank()
                ? "visit-completed:" + command.visitCaseId()
                : command.traceId();
        try {
            String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE, SCOPE, traceId, null);
            registrationRestClient.post()
                    .uri("/api/internal/registration/visits/completed")
                    .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                    .header(SecurityConstants.X_TRACE_ID, traceId)
                    .header("Idempotency-Key", command.eventId() == null ? traceId : command.eventId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(command)
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RestClientException ex) {
            log.warn("Failed to sync visit completion to registration registrationId={} visitCaseId={}",
                    command.registrationId(), command.visitCaseId(), ex);
            return false;
        }
    }
}
