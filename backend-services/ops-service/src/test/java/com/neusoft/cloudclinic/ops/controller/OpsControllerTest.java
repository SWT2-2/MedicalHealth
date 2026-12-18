package com.neusoft.cloudclinic.ops.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.same;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.ops.application.OpsAggregationService;
import com.neusoft.cloudclinic.ops.application.OpsAuditService;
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
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class OpsControllerTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final CurrentUserInfo ADMIN = new CurrentUserInfo(42L, "ADMIN", Set.of("ADMIN"), null, 99L, null,
            null, "tenant-a", 1, 1);
    private static final CurrentUserInfo DOCTOR = new CurrentUserInfo(7L, "DOCTOR", Set.of("DOCTOR"), null, 501L,
            12L, 31L, "tenant-a", 1, 1);

    private final OpsDownstreamClient downstreamClient = mock(OpsDownstreamClient.class);
    private final OpsAuditService auditService = mock(OpsAuditService.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final OpsController controller;

    OpsControllerTest() {
        OpsTargetProperties properties = new OpsTargetProperties();
        properties.setTargets(new ArrayList<>(List.of(
                target("catalog-service"), target("patient-service"))));
        OpsAggregationService aggregationService = new OpsAggregationService(properties, downstreamClient,
                auditService, idempotencyService);
        this.controller = new OpsController(aggregationService);
    }

    @BeforeEach
    void setUp() {
        when(downstreamClient.fetch(any(), any(), any(), any())).thenAnswer(invocation -> {
            OpsTargetProperties.Target target = invocation.getArgument(0);
            OpsEventStream stream = invocation.getArgument(1);
            return OpsServiceEventResult.ok(target.getServiceName(), stream,
                    OBJECT_MAPPER.createObjectNode().put("serviceName", target.getServiceName())
                            .put("stream", stream.pathSegment()));
        });
        when(downstreamClient.command(any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            OpsTargetProperties.Target target = invocation.getArgument(0);
            OpsEventStream stream = invocation.getArgument(1);
            Long eventId = invocation.getArgument(2);
            String action = invocation.getArgument(3);
            return OpsCommandResponse.ok(target.getServiceName(), stream, eventId, action,
                    OBJECT_MAPPER.createObjectNode().put("accepted", true));
        });
        when(idempotencyService.execute(any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            Supplier<?> supplier = invocation.getArgument(5);
            return supplier.get();
        });
    }

    @Test
    void targetsReturnsConfiguredTargetsForAdmin() {
        Result<List<String>> result = controller.targets(ADMIN);

        assertThat(result.getCode()).isEqualTo("SUCCESS");
        assertThat(result.getMessage()).isEqualTo("操作成功");
        assertThat(result.getData()).containsExactly("catalog-service", "patient-service");
        assertThat(result.getTraceId()).isNotBlank();
        assertThat(UUID.fromString(result.getTraceId())).hasToString(result.getTraceId());
        System.out.println("[OpsControllerTest] GET /api/ops/targets -> code=" + result.getCode()
                + ", data=" + result.getData() + ", generated traceId=" + result.getTraceId());
    }

    @Test
    void outboxAggregatesEveryTargetForAdminActor() {
        Result<OpsAggregateResponse> result = controller.outbox(ADMIN, "trace-outbox-1");

        assertThat(result.getCode()).isEqualTo("SUCCESS");
        OpsAggregateResponse response = result.getData();
        assertThat(response.stream()).isEqualTo(OpsEventStream.OUTBOX);
        assertThat(response.degraded()).isFalse();
        assertThat(response.services()).extracting(OpsServiceEventResult::serviceName)
                .containsExactly("catalog-service", "patient-service");
        assertThat(response.services()).extracting(OpsServiceEventResult::status)
                .containsOnly(OpsDownstreamStatus.OK);
        assertThat(response.services()).extracting(OpsServiceEventResult::stream)
                .containsOnly(OpsEventStream.OUTBOX);
        assertThat(response.services().get(0).data().path("stream").asText()).isEqualTo("outbox");
        ArgumentCaptor<OpsActorContext> actorCaptor = ArgumentCaptor.forClass(OpsActorContext.class);
        verify(auditService).recordAggregate(eq(OpsEventStream.OUTBOX), eq("trace-outbox-1"), actorCaptor.capture(),
                same(response));
        assertThat(actorCaptor.getValue().actorType()).isEqualTo("ACCOUNT");
        assertThat(actorCaptor.getValue().operatorId()).isEqualTo("42");
        assertThat(actorCaptor.getValue().operatorRole()).isEqualTo("ADMIN");
        assertThat(actorCaptor.getValue().tenant()).isEqualTo("tenant-a");
    }

    @Test
    void inboxUsesInboxStreamAndPropagatesTraceHeader() {
        Result<OpsAggregateResponse> result = controller.inbox(ADMIN, "trace-inbox-1");

        assertThat(result.getCode()).isEqualTo("SUCCESS");
        assertThat(result.getData().stream()).isEqualTo(OpsEventStream.INBOX);
        assertThat(result.getData().services()).extracting(OpsServiceEventResult::stream)
                .containsOnly(OpsEventStream.INBOX);
        assertThat(result.getData().services()).extracting(OpsServiceEventResult::message).containsOnly("ok");
        verify(auditService).recordAggregate(eq(OpsEventStream.INBOX), eq("trace-inbox-1"),
                any(OpsActorContext.class), same(result.getData()));
    }

    @Test
    void deadLettersUsesDeadLetterStreamEvenWithoutTraceHeader() {
        Result<OpsAggregateResponse> result = controller.deadLetters(ADMIN, null);

        assertThat(result.getCode()).isEqualTo("SUCCESS");
        assertThat(result.getData().stream()).isEqualTo(OpsEventStream.DEAD_LETTER);
        assertThat(result.getData().services()).extracting(OpsServiceEventResult::status)
                .containsOnly(OpsDownstreamStatus.OK);
        assertThat(result.getData().services()).extracting(OpsServiceEventResult::stream)
                .containsOnly(OpsEventStream.DEAD_LETTER);
        verify(auditService).recordAggregate(eq(OpsEventStream.DEAD_LETTER), isNull(), any(OpsActorContext.class),
                same(result.getData()));
    }

    @Test
    void replayDelegatesCommandWithTraceAndIdempotencyKey() {
        OpsCommandRequest request = new OpsCommandRequest("catalog-service", "outbox stuck", "ops-operator",
                "tenant-a", "patient-service", "OutboxConsumer", null, null);

        Result<OpsCommandResponse> result = controller.replay(ADMIN, "trace-replay-1", "idem-replay-1", "outbox",
                42L, request);

        assertThat(result.getCode()).isEqualTo("SUCCESS");
        OpsCommandResponse response = result.getData();
        assertThat(response.stream()).isEqualTo(OpsEventStream.OUTBOX);
        assertThat(response.eventId()).isEqualTo(42L);
        assertThat(response.action()).isEqualTo("replay");
        assertThat(response.status()).isEqualTo(OpsDownstreamStatus.OK);
        assertThat(response.data().path("accepted").asBoolean()).isTrue();
        verify(downstreamClient).command(any(), eq(OpsEventStream.OUTBOX), eq(42L), eq("replay"), eq(request),
                eq("trace-replay-1"), eq("idem-replay-1"));
        verify(auditService).recordCommand(eq(OpsEventStream.OUTBOX), eq(42L), eq("replay"), eq(request),
                eq("trace-replay-1"), eq("idem-replay-1"), any(OpsActorContext.class), same(response));
    }

    @Test
    void skipDelegatesSkipCommandOnDeadLetterStream() {
        OpsCommandRequest request = new OpsCommandRequest("patient-service", "poison event", "ops-operator",
                "tenant-a", "notification-service", "DeadLetterHandler", null, "poison");

        Result<OpsCommandResponse> result = controller.skip(ADMIN, "trace-skip-1", "idem-skip-1", "dead-letters",
                77L, request);

        assertThat(result.getCode()).isEqualTo("SUCCESS");
        assertThat(result.getData().action()).isEqualTo("skip");
        assertThat(result.getData().eventId()).isEqualTo(77L);
        assertThat(result.getData().stream()).isEqualTo(OpsEventStream.DEAD_LETTER);
        assertThat(result.getData().status()).isEqualTo(OpsDownstreamStatus.OK);
        verify(idempotencyService).execute(eq("idem-skip-1"), eq("OPS_EVENT_SKIP"),
                eq("patient-service:dead-letters:77"), any(), eq(OpsCommandResponse.class), any());
        verify(auditService).recordCommand(eq(OpsEventStream.DEAD_LETTER), eq(77L), eq("skip"), eq(request),
                eq("trace-skip-1"), eq("idem-skip-1"), any(OpsActorContext.class), same(result.getData()));
    }

    @Test
    void replayRejectsUnsupportedStreamWithIllegalArgumentException() {
        OpsCommandRequest request = new OpsCommandRequest("catalog-service", "outbox stuck", "ops-operator",
                "tenant-a");

        IllegalArgumentException ex = catchThrowableOfType(IllegalArgumentException.class,
                () -> controller.replay(ADMIN, "trace-bad", "idem-bad", "archive", 42L, request));

        assertThat(ex).hasMessage("Unsupported stream: archive");
        verify(downstreamClient, never()).command(any(), any(), any(), any(), any(), any(), any());
        verify(auditService, never()).recordCommand(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void skipRejectsUnsupportedStreamWithIllegalArgumentException() {
        OpsCommandRequest request = new OpsCommandRequest("catalog-service", "dead letter", "ops-operator",
                "tenant-a");

        IllegalArgumentException ex = catchThrowableOfType(IllegalArgumentException.class,
                () -> controller.skip(ADMIN, null, null, "inboxes", 42L, request));

        assertThat(ex).hasMessage("Unsupported stream: inboxes");
        verify(idempotencyService, never()).execute(any(), any(), any(), any(), any(), any());
    }

    @Test
    void nonAdminRoleIsForbiddenFromOpsEndpoints() {
        BusinessException targetsFailure = catchThrowableOfType(BusinessException.class,
                () -> controller.targets(DOCTOR));
        assertThat(targetsFailure.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(targetsFailure.getDetailMessage()).isEqualTo("only administrators can access ops events");

        BusinessException outboxFailure = catchThrowableOfType(BusinessException.class,
                () -> controller.outbox(DOCTOR, "trace-doctor"));
        assertThat(outboxFailure.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
        verify(downstreamClient, never()).fetch(any(), any(), any(), any());
        verify(auditService, never()).recordAggregate(any(), any(), any(), any());
    }

    @Test
    void unauthenticatedCallerIsRejectedWithAuthRequired() {
        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> controller.deadLetters(null, "trace-anonymous"));

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AUTH_REQUIRED);
        assertThat(ex.getDetailMessage()).isEqualTo("未登录或登录已过期");
        verify(downstreamClient, never()).fetch(any(), any(), any(), any());
        verify(auditService, never()).recordAggregate(any(), any(), any(), any());
    }

    private static OpsTargetProperties.Target target(String serviceName) {
        OpsTargetProperties.Target target = new OpsTargetProperties.Target();
        target.setServiceName(serviceName);
        target.setBaseUrl("http://" + serviceName + ":8080");
        target.setEnabled(true);
        return target;
    }
}
