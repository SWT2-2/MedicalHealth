package com.neusoft.cloudclinic.registration.dto;

import com.neusoft.cloudclinic.registration.domain.RegistrationStatus;
import java.math.BigDecimal;

/**
 * Internal AI registration result. Maps the persisted registration so that downstream agents never
 * have to guess field names.
 *
 * <ul>
 *   <li>{@code registrationId} &larr; {@code RegistrationResponse.id}</li>
 *   <li>{@code queueTicketId} is intentionally absent: it only exists after payment.</li>
 * </ul>
 */
public record AiRegistrationResult(Long registrationId, String registrationNo, RegistrationStatus status,
        BigDecimal registrationFee, Long chargeBillId) {
}