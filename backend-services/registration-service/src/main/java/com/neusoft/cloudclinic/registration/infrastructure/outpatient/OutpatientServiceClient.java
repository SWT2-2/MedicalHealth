package com.neusoft.cloudclinic.registration.infrastructure.outpatient;

import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.registration.dto.ApplyOutpatientQueueChangedCommand;
import com.neusoft.cloudclinic.registration.dto.ApplyOutpatientRegistrationPaidCommand;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class OutpatientServiceClient {

    private static final String CALLER_SERVICE = "registration-service";
    private static final String TARGET_SERVICE = "outpatient-service";

    private final RestClient outpatientRestClient;
    private final ServiceTokenProvider serviceTokenProvider;

    public OutpatientServiceClient(@Qualifier("outpatientRestClient") RestClient outpatientRestClient,
            ServiceTokenProvider serviceTokenProvider) {
        this.outpatientRestClient = outpatientRestClient;
        this.serviceTokenProvider = serviceTokenProvider;
    }

    public void applyRegistrationPaid(ApplyOutpatientRegistrationPaidCommand command) {
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "outpatient.visit.apply-registration-paid", command.traceId(), null);
        outpatientRestClient.post()
                .uri("/api/internal/outpatient/registration-paid-events")
                .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                .header(SecurityConstants.X_TRACE_ID, command.traceId() == null ? "" : command.traceId())
                .header("Idempotency-Key", command.eventId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(command)
                .retrieve()
                .toBodilessEntity();
    }

    public void applyQueueChanged(ApplyOutpatientQueueChangedCommand command) {
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "outpatient.visit.apply-queue-changed", command.traceId(), null);
        outpatientRestClient.post()
                .uri("/api/internal/outpatient/queue-changed-events")
                .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                .header(SecurityConstants.X_TRACE_ID, command.traceId() == null ? "" : command.traceId())
                .header("Idempotency-Key", command.eventId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(command)
                .retrieve()
                .toBodilessEntity();
    }
}
