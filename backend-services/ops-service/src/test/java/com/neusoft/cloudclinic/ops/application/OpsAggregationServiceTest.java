package com.neusoft.cloudclinic.ops.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.same;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.ops.config.OpsTargetProperties;
import com.neusoft.cloudclinic.ops.dto.OpsActorContext;
import com.neusoft.cloudclinic.ops.dto.OpsAggregateResponse;
import com.neusoft.cloudclinic.ops.dto.OpsCommandRequest;
import com.neusoft.cloudclinic.ops.dto.OpsCommandResponse;
import com.neusoft.cloudclinic.ops.dto.OpsDownstreamStatus;
import com.neusoft.cloudclinic.ops.dto.OpsEventStream;
import com.neusoft.cloudclinic.ops.dto.OpsServiceEventResult;
import com.neusoft.cloudclinic.ops.infrastructure.OpsDownstreamClient;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class OpsAggregationServiceTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final OpsActorContext ACTOR = new OpsActorContext("ACCOUNT", "42", "ADMIN", "tenant-a");

    private final OpsDownstreamClient downstreamClient = mock(OpsDownstreamClient.class);
    private final OpsAuditService auditService = mock(OpsAuditService.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);

    private OpsTargetProperties properties;
    private OpsTargetProperties.Target catalogTarget;
    private OpsTargetProperties.Target patientTarget;
    private OpsAggregationService service;
    private Map<String, Object> idempotencyStore;

    @BeforeEach
    void setUp() {
        catalogTarget = target("catalog-service", true);
        patientTarget = target("patient-service", true);
        properties = new OpsTargetProperties();
        properties.setTargets(new ArrayList<>(List.of(catalogTarget, patientTarget)));
        service = new OpsAggregationService(properties, downstreamClient, auditService, idempotencyService);
        idempotencyStore = new HashMap<>();
        when(idempotencyService.execute(any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            Supplier<?> supplier = invocation.getArgument(5);
            return idempotencyStore.computeIfAbsent(key, ignored -> supplier.get());
        });
    }

    @Test
    void aggregateFansOutToEveryEnabledTargetAndRecordsAudit() {
        when(downstreamClient.fetch(any(), any(), any(), any())).thenAnswer(invocation -> {
            OpsTargetProperties.Target target = invocation.getArgument(0);
            OpsEventStream stream = invocation.getArgument(1);
            return OpsServiceEventResult.ok(target.getServiceName(), stream, data(target.getServiceName()));
        });

        OpsAggregateResponse response = service.aggregate(OpsEventStream.OUTBOX, "trace-aggregate-1", ACTOR);

        assertThat(response.stream()).isEqualTo(OpsEventStream.OUTBOX);
        assertThat(response.degraded()).isFalse();
        assertThat(response.services()).extracting(OpsServiceEventResult::serviceName)
                .containsExactly("catalog-service", "patient-service");
        assertThat(response.services()).extracting(OpsServiceEventResult::status)
                .containsExactly(OpsDownstreamStatus.OK, OpsDownstreamStatus.OK);
        assertThat(response.services()).extracting(OpsServiceEventResult::stream)
                .containsOnly(OpsEventStream.OUTBOX);
        assertThat(response.services()).extracting(OpsServiceEventResult::message)
                .containsOnly("ok");
        assertThat(response.services().get(0).data().path("serviceName").asText()).isEqualTo("catalog-service");
        assertThat(response.services().get(1).data().path("pending").asInt()).isEqualTo(7);
        verify(downstreamClient).fetch(eq(catalogTarget), eq(OpsEventStream.OUTBOX), eq("trace-aggregate-1"),
                eq("tenant-a"));
        verify(downstreamClient).fetch(eq(patientTarget), eq(OpsEventStream.OUTBOX), eq("trace-aggregate-1"),
                eq("tenant-a"));
        verify(auditService).recordAggregate(eq(OpsEventStream.OUTBOX), eq("trace-aggregate-1"), eq(ACTOR),
                same(response));
    }

    @Test
    void aggregateDegradesWhenOneDownstreamFailsButKeepsHealthyTargets() {
        when(downstreamClient.fetch(eq(catalogTarget), any(), any(), any())).thenAnswer(invocation ->
                OpsServiceEventResult.ok("catalog-service", invocation.getArgument(1), data("catalog-service")));
        when(downstreamClient.fetch(eq(patientTarget), any(), any(), any())).thenReturn(
                OpsServiceEventResult.degraded("patient-service", OpsEventStream.INBOX, "ResourceAccessException"));

        OpsAggregateResponse response = service.aggregate(OpsEventStream.INBOX, "trace-aggregate-2", ACTOR);

        assertThat(response.degraded()).isTrue();
        assertThat(response.services()).extracting(OpsServiceEventResult::serviceName)
                .containsExactly("catalog-service", "patient-service");
        assertThat(response.services()).extracting(OpsServiceEventResult::status)
                .containsExactly(OpsDownstreamStatus.OK, OpsDownstreamStatus.DEGRADED);
        assertThat(response.services()).extracting(OpsServiceEventResult::message)
                .containsExactly("ok", "ResourceAccessException");
        assertThat(response.services().get(1).data()).isNull();
        verify(auditService).recordAggregate(eq(OpsEventStream.INBOX), eq("trace-aggregate-2"), eq(ACTOR),
                same(response));
    }

    @Test
    void aggregateReportsDisabledTargetAsDegradedWithoutCallingDownstream() {
        patientTarget.setEnabled(false);
        when(downstreamClient.fetch(eq(catalogTarget), any(), any(), any())).thenAnswer(invocation ->
                OpsServiceEventResult.ok("catalog-service", invocation.getArgument(1), data("catalog-service")));
        when(downstreamClient.fetch(eq(patientTarget), any(), any(), any())).thenReturn(
                OpsServiceEventResult.disabled("patient-service", OpsEventStream.DEAD_LETTER));

        OpsAggregateResponse response = service.aggregate(OpsEventStream.DEAD_LETTER, "trace-aggregate-3", ACTOR);

        assertThat(response.degraded()).isTrue();
        assertThat(response.services()).extracting(OpsServiceEventResult::status)
                .containsExactly(OpsDownstreamStatus.OK, OpsDownstreamStatus.DISABLED);
        assertThat(response.services().get(1).message()).isEqualTo("target disabled");
        assertThat(response.services().get(1).data()).isNull();
        verify(auditService).recordAggregate(eq(OpsEventStream.DEAD_LETTER), eq("trace-aggregate-3"), eq(ACTOR),
                same(response));
    }

    @Test
    void aggregateWithNoConfiguredTargetsIsNotDegradedButStillAudited() {
        properties.setTargets(List.of());

        OpsAggregateResponse response = service.aggregate(OpsEventStream.DEAD_LETTER, null, ACTOR);

        assertThat(response.stream()).isEqualTo(OpsEventStream.DEAD_LETTER);
        assertThat(response.services()).isEmpty();
        assertThat(response.degraded()).isFalse();
        verify(downstreamClient, never()).fetch(any(), any(), any(), any());
        verify(auditService).recordAggregate(eq(OpsEventStream.DEAD_LETTER), isNull(), eq(ACTOR), same(response));
    }

    @Test
    void replaySendsCommandThroughIdempotencyAndAuditsResult() {
        JsonNode data = OBJECT_MAPPER.createObjectNode().put("replayed", true);
        when(downstreamClient.command(eq(catalogTarget), eq(OpsEventStream.OUTBOX), eq(42L), eq("replay"), any(),
                eq("trace-replay-1"), eq("idem-replay-1")))
                .thenReturn(OpsCommandResponse.ok("catalog-service", OpsEventStream.OUTBOX, 42L, "replay", data));
        OpsCommandRequest request = new OpsCommandRequest("catalog-service", "outbox stuck", "ops-operator",
                "tenant-a", "patient-service", "OutboxConsumer", null, null);

        OpsCommandResponse response = service.replay(OpsEventStream.OUTBOX, 42L, request, "trace-replay-1",
                "idem-replay-1", ACTOR);

        assertThat(response.serviceName()).isEqualTo("catalog-service");
        assertThat(response.stream()).isEqualTo(OpsEventStream.OUTBOX);
        assertThat(response.eventId()).isEqualTo(42L);
        assertThat(response.action()).isEqualTo("replay");
        assertThat(response.status()).isEqualTo(OpsDownstreamStatus.OK);
        assertThat(response.data()).isSameAs(data);
        ArgumentCaptor<Object> idempotencyPayload = ArgumentCaptor.forClass(Object.class);
        verify(idempotencyService).execute(eq("idem-replay-1"), eq("OPS_EVENT_REPLAY"),
                eq("catalog-service:outbox:42"), idempotencyPayload.capture(), eq(OpsCommandResponse.class), any());
        assertThat(idempotencyPayload.getValue().toString())
                .contains("stream=outbox", "eventId=42", "action=replay", "operatorId=42");
        verify(downstreamClient).command(eq(catalogTarget), eq(OpsEventStream.OUTBOX), eq(42L), eq("replay"),
                eq(request), eq("trace-replay-1"), eq("idem-replay-1"));
        verify(auditService).recordCommand(eq(OpsEventStream.OUTBOX), eq(42L), eq("replay"), eq(request),
                eq("trace-replay-1"), eq("idem-replay-1"), eq(ACTOR), same(response));
    }

    @Test
    void skipSendsSkipCommandThroughIdempotencyAndAuditsResult() {
        when(downstreamClient.command(eq(catalogTarget), eq(OpsEventStream.INBOX), eq(7L), eq("skip"), any(),
                eq("trace-skip-1"), eq("idem-skip-1")))
                .thenReturn(OpsCommandResponse.ok("catalog-service", OpsEventStream.INBOX, 7L, "skip",
                        OBJECT_MAPPER.createObjectNode().put("skipped", true)));
        OpsCommandRequest request = new OpsCommandRequest("catalog-service", "poison message", "ops-operator",
                "tenant-a", "pharmacy-service", "InboxHandler", null, "poison");

        OpsCommandResponse response = service.skip(OpsEventStream.INBOX, 7L, request, "trace-skip-1", "idem-skip-1",
                ACTOR);

        assertThat(response.action()).isEqualTo("skip");
        assertThat(response.eventId()).isEqualTo(7L);
        assertThat(response.stream()).isEqualTo(OpsEventStream.INBOX);
        assertThat(response.status()).isEqualTo(OpsDownstreamStatus.OK);
        assertThat(response.data().path("skipped").asBoolean()).isTrue();
        verify(idempotencyService).execute(eq("idem-skip-1"), eq("OPS_EVENT_SKIP"),
                eq("catalog-service:inbox:7"), any(), eq(OpsCommandResponse.class), any());
        verify(auditService).recordCommand(eq(OpsEventStream.INBOX), eq(7L), eq("skip"), eq(request),
                eq("trace-skip-1"), eq("idem-skip-1"), eq(ACTOR), same(response));
    }

    @Test
    void replayOnDisabledTargetReturnsDegradedAndStillRecordsAudit() {
        catalogTarget.setEnabled(false);
        OpsCommandRequest request = new OpsCommandRequest("catalog-service", "outbox stuck", "ops-operator",
                "tenant-a");

        OpsCommandResponse response = service.replay(OpsEventStream.OUTBOX, 42L, request, "trace-replay-disabled",
                "idem-replay-disabled", ACTOR);

        assertThat(response.serviceName()).isEqualTo("catalog-service");
        assertThat(response.stream()).isEqualTo(OpsEventStream.OUTBOX);
        assertThat(response.eventId()).isEqualTo(42L);
        assertThat(response.action()).isEqualTo("replay");
        assertThat(response.status()).isEqualTo(OpsDownstreamStatus.DEGRADED);
        assertThat(response.message()).isEqualTo("target disabled");
        assertThat(response.data()).isNull();
        verify(downstreamClient, never()).command(any(), any(), any(), any(), any(), any(), any());
        verify(auditService).recordCommand(eq(OpsEventStream.OUTBOX), eq(42L), eq("replay"), eq(request),
                eq("trace-replay-disabled"), eq("idem-replay-disabled"), eq(ACTOR), same(response));
    }

    @Test
    void skipOnDisabledTargetReturnsDegradedWithoutDownstreamCall() {
        patientTarget.setEnabled(false);
        OpsCommandRequest request = new OpsCommandRequest("patient-service", "dead letter", "ops-operator", "tenant-a");

        OpsCommandResponse response = service.skip(OpsEventStream.DEAD_LETTER, 9L, request, "trace-skip-disabled",
                "idem-skip-disabled", ACTOR);

        assertThat(response.action()).isEqualTo("skip");
        assertThat(response.status()).isEqualTo(OpsDownstreamStatus.DEGRADED);
        assertThat(response.message()).isEqualTo("target disabled");
        verify(downstreamClient, never()).command(any(), any(), any(), any(), any(), any(), any());
        verify(auditService).recordCommand(eq(OpsEventStream.DEAD_LETTER), eq(9L), eq("skip"), eq(request),
                eq("trace-skip-disabled"), eq("idem-skip-disabled"), eq(ACTOR), same(response));
    }

    @Test
    void replayRejectsUnknownTargetWithValidationFailure() {
        OpsCommandRequest request = new OpsCommandRequest("billing-service", "outbox stuck", "ops-operator",
                "tenant-a");

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.replay(OpsEventStream.OUTBOX, 42L, request, "trace-unknown", "idem-unknown", ACTOR));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(ex.getDetailMessage()).isEqualTo("Unknown ops target service");
        verify(downstreamClient, never()).command(any(), any(), any(), any(), any(), any(), any());
        verify(auditService, never()).recordCommand(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void skipRejectsUnknownTargetWithValidationFailure() {
        OpsCommandRequest request = new OpsCommandRequest("unknown-service", "dead letter", "ops-operator",
                "tenant-a");

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.skip(OpsEventStream.DEAD_LETTER, 9L, request, "trace-unknown", "idem-unknown", ACTOR));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(ex.getDetailMessage()).isEqualTo("Unknown ops target service");
        verify(downstreamClient, never()).command(any(), any(), any(), any(), any(), any(), any());
        verify(auditService, never()).recordCommand(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void duplicateIdempotencyKeyReusesFirstResponseAndExecutesCommandOnce() {
        when(downstreamClient.command(any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            OpsEventStream stream = invocation.getArgument(1);
            Long eventId = invocation.getArgument(2);
            String action = invocation.getArgument(3);
            return OpsCommandResponse.ok("catalog-service", stream, eventId, action, data("catalog-service"));
        });
        OpsCommandRequest request = new OpsCommandRequest("catalog-service", "outbox stuck", "ops-operator",
                "tenant-a");

        OpsCommandResponse first = service.replay(OpsEventStream.OUTBOX, 42L, request, "trace-dup", "idem-dup",
                ACTOR);
        OpsCommandResponse second = service.replay(OpsEventStream.OUTBOX, 42L, request, "trace-dup", "idem-dup",
                ACTOR);

        assertThat(second).isSameAs(first);
        assertThat(second.status()).isEqualTo(OpsDownstreamStatus.OK);
        verify(downstreamClient, times(1)).command(any(), any(), any(), any(), any(), any(), any());
        verify(auditService, times(1)).recordCommand(any(), any(), any(), any(), any(), any(), any(), any());
        verify(idempotencyService, times(2)).execute(eq("idem-dup"), eq("OPS_EVENT_REPLAY"),
                eq("catalog-service:outbox:42"), any(), eq(OpsCommandResponse.class), any());
    }

    @Test
    void targetServiceNamesMirrorConfiguredTargets() {
        assertThat(service.targetServiceNames()).containsExactly("catalog-service", "patient-service");
    }

    private static OpsTargetProperties.Target target(String serviceName, boolean enabled) {
        OpsTargetProperties.Target target = new OpsTargetProperties.Target();
        target.setServiceName(serviceName);
        target.setBaseUrl("http://" + serviceName + ":8080");
        target.setEnabled(enabled);
        return target;
    }

    private static JsonNode data(String serviceName) {
        return OBJECT_MAPPER.createObjectNode().put("serviceName", serviceName).put("pending", 7);
    }
}
