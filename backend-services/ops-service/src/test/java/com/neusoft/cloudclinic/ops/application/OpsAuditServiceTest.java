package com.neusoft.cloudclinic.ops.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ops.domain.OpsCommandAudit;
import com.neusoft.cloudclinic.ops.domain.OpsQueryAudit;
import com.neusoft.cloudclinic.ops.domain.OpsTargetHealthSnapshot;
import com.neusoft.cloudclinic.ops.dto.OpsActorContext;
import com.neusoft.cloudclinic.ops.dto.OpsAggregateResponse;
import com.neusoft.cloudclinic.ops.dto.OpsCommandRequest;
import com.neusoft.cloudclinic.ops.dto.OpsCommandResponse;
import com.neusoft.cloudclinic.ops.dto.OpsEventStream;
import com.neusoft.cloudclinic.ops.dto.OpsServiceEventResult;
import com.neusoft.cloudclinic.ops.repository.OpsCommandAuditRepository;
import com.neusoft.cloudclinic.ops.repository.OpsQueryAuditRepository;
import com.neusoft.cloudclinic.ops.repository.OpsTargetHealthSnapshotRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class OpsAuditServiceTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final OpsActorContext ACTOR = new OpsActorContext("ACCOUNT", "42", "ADMIN", "tenant-a");

    private final OpsQueryAuditRepository queryAuditRepository = mock(OpsQueryAuditRepository.class);
    private final OpsTargetHealthSnapshotRepository healthSnapshotRepository =
            mock(OpsTargetHealthSnapshotRepository.class);
    private final OpsCommandAuditRepository commandAuditRepository = mock(OpsCommandAuditRepository.class);

    private final OpsAuditService service = new OpsAuditService(queryAuditRepository, healthSnapshotRepository,
            commandAuditRepository, OBJECT_MAPPER);

    @Test
    void recordAggregatePersistsQueryAuditAndPerTargetSnapshots() {
        OpsAggregateResponse response = new OpsAggregateResponse(OpsEventStream.OUTBOX, true, List.of(
                OpsServiceEventResult.ok("catalog-service", OpsEventStream.OUTBOX, data()),
                OpsServiceEventResult.degraded("patient-service", OpsEventStream.OUTBOX, "ResourceAccessException")));
        when(queryAuditRepository.save(any(OpsQueryAudit.class))).thenAnswer(invocation -> {
            OpsQueryAudit audit = invocation.getArgument(0);
            ReflectionTestUtils.setField(audit, "id", 501L);
            return audit;
        });

        service.recordAggregate(OpsEventStream.OUTBOX, "trace-9f1c", ACTOR, response);

        ArgumentCaptor<OpsQueryAudit> queryCaptor = ArgumentCaptor.forClass(OpsQueryAudit.class);
        verify(queryAuditRepository).save(queryCaptor.capture());
        OpsQueryAudit savedQuery = queryCaptor.getValue();
        assertThat(savedQuery.getId()).isEqualTo(501L);
        assertThat(savedQuery.getStream()).isEqualTo("outbox");
        assertThat(savedQuery.getOperatorId()).isEqualTo("42");
        assertThat(savedQuery.getOperatorRole()).isEqualTo("ADMIN");
        assertThat(savedQuery.getActorType()).isEqualTo("ACCOUNT");
        assertThat(savedQuery.getTenant()).isEqualTo("tenant-a");
        assertThat(savedQuery.getTraceId()).isEqualTo("trace-9f1c");
        assertThat(savedQuery.getTargetCount()).isEqualTo(2);
        assertThat(savedQuery.getDegraded()).isTrue();

        ArgumentCaptor<OpsTargetHealthSnapshot> snapshotCaptor =
                ArgumentCaptor.forClass(OpsTargetHealthSnapshot.class);
        verify(healthSnapshotRepository, times(2)).save(snapshotCaptor.capture());
        List<OpsTargetHealthSnapshot> snapshots = snapshotCaptor.getAllValues();
        assertThat(snapshots).extracting(OpsTargetHealthSnapshot::getServiceName)
                .containsExactly("catalog-service", "patient-service");
        assertThat(snapshots).extracting(OpsTargetHealthSnapshot::getStatus)
                .containsExactly("OK", "DEGRADED");
        assertThat(snapshots).extracting(OpsTargetHealthSnapshot::getMessage)
                .containsExactly("ok", "ResourceAccessException");
        assertThat(snapshots).extracting(OpsTargetHealthSnapshot::getStream).containsOnly("outbox");
        assertThat(snapshots).extracting(OpsTargetHealthSnapshot::getTenant).containsOnly("tenant-a");
        assertThat(snapshots).extracting(OpsTargetHealthSnapshot::getTraceId).containsOnly("trace-9f1c");
        assertThat(snapshots).extracting(OpsTargetHealthSnapshot::getQueryAudit).containsOnly(savedQuery);
        assertThat(snapshots).allSatisfy(snapshot -> assertThat(snapshot.getCheckedAt()).isNotNull());
        assertThat(snapshots.get(0).getCheckedAt()).isEqualTo(snapshots.get(1).getCheckedAt());
    }

    @Test
    void recordAggregateTruncatesOverlongSnapshotMessageTo255Characters() {
        String overlongMessage = "x".repeat(300);
        OpsAggregateResponse response = new OpsAggregateResponse(OpsEventStream.INBOX, true, List.of(
                OpsServiceEventResult.degraded("catalog-service", OpsEventStream.INBOX, overlongMessage)));
        when(queryAuditRepository.save(any(OpsQueryAudit.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.recordAggregate(OpsEventStream.INBOX, "trace-truncate", ACTOR, response);

        ArgumentCaptor<OpsTargetHealthSnapshot> snapshotCaptor =
                ArgumentCaptor.forClass(OpsTargetHealthSnapshot.class);
        verify(healthSnapshotRepository).save(snapshotCaptor.capture());
        assertThat(snapshotCaptor.getValue().getMessage())
                .hasSize(255)
                .isEqualTo(overlongMessage.substring(0, 255));
        assertThat(snapshotCaptor.getValue().getStatus()).isEqualTo("DEGRADED");
    }

    @Test
    void recordAggregateKeepsNullMessageAndEmptyServiceList() {
        OpsAggregateResponse response = new OpsAggregateResponse(OpsEventStream.DEAD_LETTER, false, List.of());
        when(queryAuditRepository.save(any(OpsQueryAudit.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.recordAggregate(OpsEventStream.DEAD_LETTER, null, ACTOR, response);

        ArgumentCaptor<OpsQueryAudit> queryCaptor = ArgumentCaptor.forClass(OpsQueryAudit.class);
        verify(queryAuditRepository).save(queryCaptor.capture());
        assertThat(queryCaptor.getValue().getTargetCount()).isZero();
        assertThat(queryCaptor.getValue().getDegraded()).isFalse();
        assertThat(queryCaptor.getValue().getTraceId()).isNull();
        assertThat(queryCaptor.getValue().getStream()).isEqualTo("dead-letters");
        verify(healthSnapshotRepository, never()).save(any());
    }

    @Test
    void recordAggregateStoresNullMessageForDegradedTargetWithoutDetail() {
        OpsAggregateResponse response = new OpsAggregateResponse(OpsEventStream.INBOX, true, List.of(
                OpsServiceEventResult.degraded("catalog-service", OpsEventStream.INBOX, null)));
        when(queryAuditRepository.save(any(OpsQueryAudit.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.recordAggregate(OpsEventStream.INBOX, "trace-null-message", ACTOR, response);

        ArgumentCaptor<OpsTargetHealthSnapshot> snapshotCaptor =
                ArgumentCaptor.forClass(OpsTargetHealthSnapshot.class);
        verify(healthSnapshotRepository).save(snapshotCaptor.capture());
        assertThat(snapshotCaptor.getValue().getMessage()).isNull();
        assertThat(snapshotCaptor.getValue().getStatus()).isEqualTo("DEGRADED");
    }

    @Test
    void recordCommandPersistsActorOperatorTenantAndSerializedPayloads() throws Exception {
        OpsCommandRequest request = new OpsCommandRequest("catalog-service", "outbox stuck", "fallback-operator",
                "fallback-tenant", "patient-service", "OutboxConsumer", "archive-none", "not-skipped");
        OpsCommandResponse response = OpsCommandResponse.ok("catalog-service", OpsEventStream.OUTBOX, 42L, "replay",
                OBJECT_MAPPER.createObjectNode().put("replayed", true));

        service.recordCommand(OpsEventStream.OUTBOX, 42L, "replay", request, "trace-7", "idem-7", ACTOR, response);

        ArgumentCaptor<OpsCommandAudit> auditCaptor = ArgumentCaptor.forClass(OpsCommandAudit.class);
        verify(commandAuditRepository).save(auditCaptor.capture());
        OpsCommandAudit audit = auditCaptor.getValue();
        assertThat(audit.getStream()).isEqualTo("outbox");
        assertThat(audit.getEventId()).isEqualTo(42L);
        assertThat(audit.getAction()).isEqualTo("replay");
        assertThat(audit.getServiceName()).isEqualTo("catalog-service");
        assertThat(audit.getSubscriberService()).isEqualTo("patient-service");
        assertThat(audit.getHandlerName()).isEqualTo("OutboxConsumer");
        assertThat(audit.getOperatorId()).isEqualTo("42");
        assertThat(audit.getOperatorRole()).isEqualTo("ADMIN");
        assertThat(audit.getActorType()).isEqualTo("ACCOUNT");
        assertThat(audit.getTenant()).isEqualTo("tenant-a");
        assertThat(audit.getTraceId()).isEqualTo("trace-7");
        assertThat(audit.getIdempotencyKey()).isEqualTo("idem-7");
        assertThat(audit.getResultStatus()).isEqualTo("OK");
        assertThat(audit.getResultMessage()).isEqualTo("ok");

        JsonNode requestJson = OBJECT_MAPPER.readTree(audit.getRequestJson());
        assertThat(requestJson.path("serviceName").asText()).isEqualTo("catalog-service");
        assertThat(requestJson.path("reason").asText()).isEqualTo("outbox stuck");
        assertThat(requestJson.path("subscriberService").asText()).isEqualTo("patient-service");
        assertThat(requestJson.path("handlerName").asText()).isEqualTo("OutboxConsumer");
        assertThat(requestJson.path("skipReason").asText()).isEqualTo("not-skipped");

        JsonNode responseJson = OBJECT_MAPPER.readTree(audit.getResponseJson());
        assertThat(responseJson.path("eventId").asLong()).isEqualTo(42L);
        assertThat(responseJson.path("action").asText()).isEqualTo("replay");
        assertThat(responseJson.path("status").asText()).isEqualTo("OK");
        assertThat(responseJson.path("data").path("replayed").asBoolean()).isTrue();
    }

    @Test
    void recordCommandFallsBackToRequestOperatorAndTenantWhenActorValuesAreBlank() {
        OpsActorContext anonymousActor = new OpsActorContext("SERVICE", "  ", null, null);
        OpsCommandRequest request = new OpsCommandRequest("catalog-service", "dead letter", "fallback-operator",
                "fallback-tenant");

        service.recordCommand(OpsEventStream.DEAD_LETTER, 9L, "skip", request, "trace-8", "idem-8", anonymousActor,
                OpsCommandResponse.degraded("catalog-service", OpsEventStream.DEAD_LETTER, 9L, "skip",
                        "target disabled"));

        ArgumentCaptor<OpsCommandAudit> auditCaptor = ArgumentCaptor.forClass(OpsCommandAudit.class);
        verify(commandAuditRepository).save(auditCaptor.capture());
        OpsCommandAudit audit = auditCaptor.getValue();
        assertThat(audit.getOperatorId()).isEqualTo("fallback-operator");
        assertThat(audit.getTenant()).isEqualTo("fallback-tenant");
        assertThat(audit.getActorType()).isEqualTo("SERVICE");
        assertThat(audit.getOperatorRole()).isNull();
        assertThat(audit.getStream()).isEqualTo("dead-letters");
        assertThat(audit.getAction()).isEqualTo("skip");
        assertThat(audit.getResultStatus()).isEqualTo("DEGRADED");
        assertThat(audit.getResultMessage()).isEqualTo("target disabled");
        assertThat(audit.getResponseJson()).contains("\"status\":\"DEGRADED\"");
    }

    @Test
    void recordCommandTruncatesOverlongResultMessageTo255Characters() {
        String overlongMessage = "y".repeat(400);
        OpsCommandRequest request = new OpsCommandRequest("catalog-service", "outbox stuck", "ops-operator",
                "tenant-a");

        service.recordCommand(OpsEventStream.OUTBOX, 42L, "replay", request, "trace-9", "idem-9", ACTOR,
                OpsCommandResponse.degraded("catalog-service", OpsEventStream.OUTBOX, 42L, "replay", overlongMessage));

        ArgumentCaptor<OpsCommandAudit> auditCaptor = ArgumentCaptor.forClass(OpsCommandAudit.class);
        verify(commandAuditRepository).save(auditCaptor.capture());
        assertThat(auditCaptor.getValue().getResultMessage())
                .hasSize(255)
                .isEqualTo(overlongMessage.substring(0, 255));
        assertThat(auditCaptor.getValue().getResultStatus()).isEqualTo("DEGRADED");
    }

    @Test
    void recordCommandPersistsNullSubscriberAndHandlerWhenRequestOmitsThem() {
        OpsCommandRequest request = new OpsCommandRequest("catalog-service", "outbox stuck", null, null);

        service.recordCommand(OpsEventStream.OUTBOX, 42L, "replay", request, null, null,
                new OpsActorContext("SERVICE", null, null, null),
                OpsCommandResponse.ok("catalog-service", OpsEventStream.OUTBOX, 42L, "replay", data()));

        ArgumentCaptor<OpsCommandAudit> auditCaptor = ArgumentCaptor.forClass(OpsCommandAudit.class);
        verify(commandAuditRepository).save(auditCaptor.capture());
        OpsCommandAudit audit = auditCaptor.getValue();
        assertThat(audit.getSubscriberService()).isNull();
        assertThat(audit.getHandlerName()).isNull();
        assertThat(audit.getOperatorId()).isNull();
        assertThat(audit.getTenant()).isNull();
        assertThat(audit.getOperatorRole()).isNull();
        assertThat(audit.getTraceId()).isNull();
        assertThat(audit.getIdempotencyKey()).isNull();
        assertThat(audit.getRequestJson()).contains("\"serviceName\":\"catalog-service\"");
        assertThat(audit.getResultStatus()).isEqualTo("OK");
        verify(queryAuditRepository, never()).save(any());
        verify(healthSnapshotRepository, never()).save(any());
    }

    private static JsonNode data() {
        return OBJECT_MAPPER.createObjectNode().put("pending", 3);
    }
}