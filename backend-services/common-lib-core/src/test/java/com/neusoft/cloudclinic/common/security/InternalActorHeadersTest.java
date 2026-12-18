package com.neusoft.cloudclinic.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

class InternalActorHeadersTest {

    @Test
    void roundTripsEnvelopeThroughHeaders() {
        InternalActorEnvelope envelope = new InternalActorEnvelope(11L, "DOCTOR", 22L, null, 33L, 44L,
                "default");

        HttpHeaders headers = InternalActorHeaders.toHeaders(envelope);

        assertThat(headers.getFirst(InternalActorHeaders.X_ACTOR_ACCOUNT_ID)).isEqualTo("11");
        assertThat(headers.getFirst(InternalActorHeaders.X_ACTOR_ROLE)).isEqualTo("DOCTOR");
        assertThat(headers.getFirst(InternalActorHeaders.X_ACTOR_STAFF_ID)).isEqualTo("22");
        assertThat(headers.getFirst(InternalActorHeaders.X_ACTOR_TARGET_PATIENT_ID)).isEqualTo("33");
        assertThat(headers.getFirst(InternalActorHeaders.X_ACTOR_TARGET_DOCTOR_STAFF_ID)).isEqualTo("44");
        assertThat(headers.getFirst(InternalActorHeaders.X_ACTOR_TENANT_ID)).isEqualTo("default");
        assertThat(headers.getFirst(InternalActorHeaders.X_ACTOR_PATIENT_ID)).isNull();
        assertThat(InternalActorHeaders.fromHeaders(headers)).isEqualTo(envelope);
    }

    @Test
    void absentHeadersReturnNullSoOptionalEnvelopeEndpointsStayCompatible() {
        HttpHeaders headers = new HttpHeaders();

        assertThat(InternalActorHeaders.fromHeaders(headers)).isNull();
        assertThat(InternalActorHeaders.hasActorHeaders(headers)).isFalse();
        assertThat(InternalActorHeaders.fromHeaders(null)).isNull();
    }

    @Test
    void parsesHeaderMapCaseInsensitivelyAndNormalizesRole() {
        Map<String, String> headers = Map.of(
                "x-actor-account-id", "7",
                "x-actor-role", " patient ",
                "x-actor-patient-id", "100",
                "x-actor-target-patient-id", "100",
                "x-actor-tenant-id", "default");

        InternalActorEnvelope envelope = InternalActorHeaders.fromHeaderMap(headers);

        assertThat(envelope).isEqualTo(new InternalActorEnvelope(7L, "PATIENT", null, 100L, 100L, null,
                "default"));
    }

    @Test
    void rejectsNonNumericActorIdHeader() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(InternalActorHeaders.X_ACTOR_ROLE, "DOCTOR");
        headers.set(InternalActorHeaders.X_ACTOR_STAFF_ID, "not-a-number");

        assertThatThrownBy(() -> InternalActorHeaders.fromHeaders(headers))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void requireActorRejectsMissingHeaders() {
        assertThatThrownBy(() -> InternalActorHeaders.requireActor(new HttpHeaders()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void toHeaderMapSkipsNullComponents() {
        Map<String, String> headers = InternalActorHeaders.toHeaderMap(
                new InternalActorEnvelope(null, "ADMIN", null, null, 12L, null, null));

        assertThat(headers).containsOnlyKeys(InternalActorHeaders.X_ACTOR_ROLE,
                InternalActorHeaders.X_ACTOR_TARGET_PATIENT_ID);
        assertThat(headers.get(InternalActorHeaders.X_ACTOR_ROLE)).isEqualTo("ADMIN");
    }
}
