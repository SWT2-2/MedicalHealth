package com.neusoft.cloudclinic.billing.infrastructure.registration;

import com.neusoft.cloudclinic.billing.dto.ApplyRegistrationPaymentSucceededCommand;
import com.neusoft.cloudclinic.billing.dto.ApplyRegistrationRefundTerminalCommand;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class RegistrationServiceClient {

    private static final String CALLER_SERVICE = "billing-service";
    private static final String TARGET_SERVICE = "registration-service";

    private final RestClient registrationRestClient;
    private final ServiceTokenProvider serviceTokenProvider;

    public RegistrationServiceClient(@Qualifier("registrationRestClient") RestClient registrationRestClient,
            ServiceTokenProvider serviceTokenProvider) {
        this.registrationRestClient = registrationRestClient;
        this.serviceTokenProvider = serviceTokenProvider;
    }

    public void applyPaymentSucceeded(ApplyRegistrationPaymentSucceededCommand command) {
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "registration.payment.apply", command.traceId(), null);
        registrationRestClient.post()
                .uri("/api/internal/registration/payments/succeeded")
                .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                .header(SecurityConstants.X_TRACE_ID, command.traceId() == null ? "" : command.traceId())
                .header("Idempotency-Key", command.eventId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(command)
                .retrieve()
                .toBodilessEntity();
    }

    public void applyRefundTerminal(ApplyRegistrationRefundTerminalCommand command) {
        String token = serviceTokenProvider.generateToken(CALLER_SERVICE, TARGET_SERVICE,
                "registration.refund.apply-terminal", command.traceId(), null);
        registrationRestClient.post()
                .uri("/api/internal/registration/refund-terminal-events")
                .header(HttpHeaders.AUTHORIZATION, SecurityConstants.BEARER_PREFIX + token)
                .header(SecurityConstants.X_TRACE_ID, command.traceId() == null ? "" : command.traceId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(command)
                .retrieve()
                .toBodilessEntity();
    }
}
