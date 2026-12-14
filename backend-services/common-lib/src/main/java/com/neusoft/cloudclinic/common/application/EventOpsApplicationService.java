package com.neusoft.cloudclinic.common.application;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.domain.ArchiveImpact;
import com.neusoft.cloudclinic.common.domain.DeliveryStatus;
import com.neusoft.cloudclinic.common.domain.InboxEvent;
import com.neusoft.cloudclinic.common.domain.InboxStatus;
import com.neusoft.cloudclinic.common.domain.OutboxDelivery;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import com.neusoft.cloudclinic.common.dto.OpsEventCommandRequest;
import com.neusoft.cloudclinic.common.dto.OpsEventCommandResponse;
import com.neusoft.cloudclinic.common.dto.OpsEventRecordResponse;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.InboxEventRepository;
import com.neusoft.cloudclinic.common.repository.OutboxDeliveryRepository;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EventOpsApplicationService {

    private static final String OUTBOX = "outbox";
    private static final String INBOX = "inbox";
    private static final String DEAD_LETTERS = "dead-letters";

    private final OutboxEventRepository outboxEventRepository;
    private final InboxEventRepository inboxEventRepository;
    private final OutboxDeliveryRepository outboxDeliveryRepository;

    public EventOpsApplicationService(OutboxEventRepository outboxEventRepository,
            InboxEventRepository inboxEventRepository, OutboxDeliveryRepository outboxDeliveryRepository) {
        this.outboxEventRepository = outboxEventRepository;
        this.inboxEventRepository = inboxEventRepository;
        this.outboxDeliveryRepository = outboxDeliveryRepository;
    }

    @Transactional(readOnly = true)
    public List<OpsEventRecordResponse> list(String stream) {
        return switch (stream) {
            case OUTBOX -> listOutbox();
            case INBOX -> inboxEventRepository.findAll().stream().map(this::inboxRecord).toList();
            case DEAD_LETTERS -> listDeadLetters();
            default -> throw unsupportedStream(stream);
        };
    }

    @Transactional
    public OpsEventCommandResponse replay(String stream, Long eventId, OpsEventCommandRequest request) {
        OpsEventCommandRequest effective = safeRequest(request);
        return switch (stream) {
            case OUTBOX -> replayOutbox(eventId, effective);
            case INBOX -> replayInbox(requireInbox(eventId, effective), stream);
            case DEAD_LETTERS -> replayDeadLetter(eventId, effective);
            default -> throw unsupportedStream(stream);
        };
    }

    @Transactional
    public OpsEventCommandResponse skip(String stream, Long eventId, OpsEventCommandRequest request) {
        OpsEventCommandRequest effective = safeRequest(request);
        return switch (stream) {
            case OUTBOX -> skipOutboxDelivery(eventId, effective, stream);
            case INBOX -> skipInbox(requireInbox(eventId, effective), effective, stream);
            case DEAD_LETTERS -> skipDeadLetter(eventId, effective);
            default -> throw unsupportedStream(stream);
        };
    }

    private List<OpsEventRecordResponse> listOutbox() {
        List<OpsEventRecordResponse> records = new ArrayList<>();
        outboxEventRepository.findAll().stream().map(this::outboxRecord).forEach(records::add);
        outboxDeliveryRepository.findAll().stream().map(this::deliveryRecord).forEach(records::add);
        return records.stream()
                .sorted(Comparator.comparing(OpsEventRecordResponse::id,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private List<OpsEventRecordResponse> listDeadLetters() {
        List<OpsEventRecordResponse> records = new ArrayList<>();
        outboxEventRepository.findByStatus(OutboxStatus.DEAD_LETTERED).stream()
                .map(this::outboxRecord)
                .forEach(records::add);
        outboxDeliveryRepository.findByDeliveryStatus(DeliveryStatus.DEAD_LETTERED).stream()
                .map(this::deliveryRecord)
                .forEach(records::add);
        inboxEventRepository.findByStatus(InboxStatus.DEAD_LETTERED).stream()
                .map(this::inboxRecord)
                .forEach(records::add);
        return records.stream()
                .sorted(Comparator.comparing(OpsEventRecordResponse::id,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private OpsEventCommandResponse replayOutbox(Long eventId, OpsEventCommandRequest request) {
        if (hasText(request.subscriberService()) || hasText(request.handlerName())) {
            OutboxDelivery delivery = findDeliveryForOutboxCommand(eventId, request);
            delivery.setDeliveryStatus(DeliveryStatus.PENDING);
            delivery.setAttemptCount(0);
            delivery.setLastError(null);
            delivery.setLastAttemptAt(null);
            delivery.setNextRetryAt(null);
            delivery.setDeliveredAt(null);
            delivery.setManualSkip(false);
            delivery.setSkipReason(null);
            delivery.setArchiveImpact(null);
            delivery.setSkippedBy(null);
            delivery.setSkippedAt(null);
            return deliveryCommand(OUTBOX, eventId, "replay", delivery);
        }
        OutboxEvent event = requireOutboxEvent(eventId);
        if (event.getStatus() == OutboxStatus.PUBLISHED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "published outbox event cannot be replayed");
        }
        event.setStatus(OutboxStatus.NEW);
        event.setRetryCount(0);
        event.setNextRetryAt(null);
        event.setPublishedAt(null);
        return new OpsEventCommandResponse(OUTBOX, eventId, "replay", "OUTBOX_EVENT", event.getEventId(),
                null, null, event.getStatus().name(), false, null);
    }

    private OpsEventCommandResponse replayDeadLetter(Long eventId, OpsEventCommandRequest request) {
        // Only delivery rows carry a subscriberService; inbox rows also have a handlerName, so
        // checking both would misroute dead-letter inbox rows to the delivery replier.
        if (hasText(request.subscriberService())) {
            return replayOutbox(eventId, request);
        }
        return inboxEventRepository.findById(eventId)
                .filter(inbox -> inbox.getStatus() == InboxStatus.DEAD_LETTERED)
                .map(inbox -> replayInbox(inbox, DEAD_LETTERS))
                .orElseGet(() -> {
                    OutboxEvent event = requireOutboxEvent(eventId);
                    if (event.getStatus() != OutboxStatus.DEAD_LETTERED) {
                        throw new BusinessException(ErrorCode.STATE_CONFLICT, "outbox event is not dead-lettered");
                    }
                    event.setStatus(OutboxStatus.NEW);
                    event.setRetryCount(0);
                    event.setNextRetryAt(null);
                    event.setPublishedAt(null);
                    return new OpsEventCommandResponse(DEAD_LETTERS, eventId, "replay", "OUTBOX_EVENT",
                            event.getEventId(), null, null, event.getStatus().name(), false, null);
                });
    }

    private OpsEventCommandResponse replayInbox(InboxEvent inbox, String stream) {
        if (inbox.getStatus() == InboxStatus.PROCESSED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "processed inbox event cannot be replayed");
        }
        inbox.setStatus(InboxStatus.RECEIVED);
        inbox.setRetryCount(0);
        inbox.setLastError(null);
        inbox.setProcessedAt(null);
        inbox.setManualSkip(false);
        inbox.setSkipReason(null);
        inbox.setArchiveImpact(null);
        inbox.setSkippedBy(null);
        inbox.setSkippedAt(null);
        return inboxCommand(stream, inbox.getId(), "replay", inbox);
    }

    private OpsEventCommandResponse skipOutboxDelivery(Long eventId, OpsEventCommandRequest request, String stream) {
        if (!hasText(request.subscriberService()) && !hasText(request.handlerName())) {
            // Event-level skip: there is no delivery row to address, mark the event terminal so the
            // ops UI action works for the outbox list rows.
            OutboxEvent event = requireOutboxEvent(eventId);
            if (event.getStatus() == OutboxStatus.PUBLISHED) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "published outbox event cannot be skipped");
            }
            event.setStatus(OutboxStatus.SKIPPED);
            return new OpsEventCommandResponse(stream, eventId, "skip", "OUTBOX_EVENT", event.getEventId(),
                    null, null, event.getStatus().name(), true, skipReason(request));
        }
        OutboxDelivery delivery = findDeliveryForOutboxCommand(eventId, request);
        delivery.setDeliveryStatus(DeliveryStatus.DELIVERED);
        delivery.setDeliveredAt(LocalDateTime.now());
        delivery.setLastError(null);
        delivery.setManualSkip(true);
        delivery.setSkipReason(skipReason(request));
        delivery.setArchiveImpact(archiveImpact(request));
        delivery.setSkippedBy(request.operator());
        delivery.setSkippedAt(LocalDateTime.now());
        return deliveryCommand(stream, eventId, "skip", delivery);
    }

    private OpsEventCommandResponse skipDeadLetter(Long eventId, OpsEventCommandRequest request) {
        if (hasText(request.subscriberService())) {
            return skipOutboxDelivery(eventId, request, DEAD_LETTERS);
        }
        return inboxEventRepository.findById(eventId)
                .filter(inbox -> inbox.getStatus() == InboxStatus.DEAD_LETTERED)
                .map(inbox -> skipInbox(inbox, request, DEAD_LETTERS))
                .orElseGet(() -> {
                    OutboxEvent event = requireOutboxEvent(eventId);
                    if (event.getStatus() != OutboxStatus.DEAD_LETTERED) {
                        throw new BusinessException(ErrorCode.STATE_CONFLICT, "dead-letter event not found");
                    }
                    event.setStatus(OutboxStatus.SKIPPED);
                    return new OpsEventCommandResponse(DEAD_LETTERS, eventId, "skip", "OUTBOX_EVENT",
                            event.getEventId(), null, null, event.getStatus().name(), true, skipReason(request));
                });
    }

    private OpsEventCommandResponse skipInbox(InboxEvent inbox, OpsEventCommandRequest request, String stream) {
        if (inbox.getStatus() == InboxStatus.PROCESSED) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "processed inbox event cannot be skipped");
        }
        inbox.setStatus(InboxStatus.SKIPPED_OLD_VERSION);
        inbox.setProcessedAt(LocalDateTime.now());
        inbox.setLastError(null);
        inbox.setManualSkip(true);
        inbox.setSkipReason(skipReason(request));
        inbox.setArchiveImpact(archiveImpact(request));
        inbox.setSkippedBy(request.operator());
        inbox.setSkippedAt(LocalDateTime.now());
        return inboxCommand(stream, inbox.getId(), "skip", inbox);
    }

    private InboxEvent requireInbox(Long eventId, OpsEventCommandRequest request) {
        InboxEvent inbox = inboxEventRepository.findById(eventId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (hasText(request.handlerName()) && !request.handlerName().equals(inbox.getHandlerName())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "handlerName does not match inbox event");
        }
        return inbox;
    }

    private OutboxEvent requireOutboxEvent(Long eventId) {
        return outboxEventRepository.findById(eventId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private OutboxDelivery findDeliveryForOutboxCommand(Long eventId, OpsEventCommandRequest request) {
        requireText(request.subscriberService(), "subscriberService is required for handler-level outbox command");
        requireText(request.handlerName(), "handlerName is required for handler-level outbox command");
        return outboxDeliveryRepository.findById(eventId)
                .filter(delivery -> request.subscriberService().equals(delivery.getSubscriberService())
                        && request.handlerName().equals(delivery.getHandlerName()))
                .or(() -> outboxEventRepository.findById(eventId)
                        .flatMap(event -> outboxDeliveryRepository.findByEventIdAndSubscriberServiceAndHandlerName(
                                event.getEventId(), request.subscriberService(), request.handlerName())))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private OpsEventCommandRequest safeRequest(OpsEventCommandRequest request) {
        return request != null ? request
                : new OpsEventCommandRequest(null, null, null, null, null, null, null, null);
    }

    private OpsEventRecordResponse outboxRecord(OutboxEvent event) {
        return new OpsEventRecordResponse(event.getId(), "OUTBOX_EVENT", event.getEventId(), event.getEventType(),
                null, null, null, event.getAggregateType(), event.getAggregateId(), event.getStatus().name(),
                event.getRetryCount(), null, event.getTraceId(), false, null, null, event.getNextRetryAt(),
                event.getPublishedAt(), null);
    }

    private OpsEventRecordResponse deliveryRecord(OutboxDelivery delivery) {
        return new OpsEventRecordResponse(delivery.getId(), "OUTBOX_DELIVERY", delivery.getEventId(), null,
                delivery.getSubscriberService(), delivery.getHandlerName(), null, null, null,
                delivery.getDeliveryStatus().name(), delivery.getAttemptCount(), delivery.getLastError(), null,
                delivery.getManualSkip(), delivery.getSkipReason(), delivery.getArchiveImpact(),
                delivery.getNextRetryAt(), delivery.getDeliveredAt(), delivery.getSkippedAt());
    }

    private OpsEventRecordResponse inboxRecord(InboxEvent inbox) {
        return new OpsEventRecordResponse(inbox.getId(), "INBOX_EVENT", inbox.getEventId(), inbox.getEventType(),
                null, inbox.getHandlerName(), inbox.getSourceService(), null, inbox.getAggregateId(),
                inbox.getStatus().name(), inbox.getRetryCount(), inbox.getLastError(), inbox.getTraceId(),
                inbox.getManualSkip(), inbox.getSkipReason(), inbox.getArchiveImpact(), null, inbox.getProcessedAt(),
                inbox.getSkippedAt());
    }

    private OpsEventCommandResponse deliveryCommand(String stream, Long eventId, String action,
            OutboxDelivery delivery) {
        return new OpsEventCommandResponse(stream, eventId, action, "OUTBOX_DELIVERY", delivery.getEventId(),
                delivery.getSubscriberService(), delivery.getHandlerName(), delivery.getDeliveryStatus().name(),
                delivery.getManualSkip(), delivery.getSkipReason());
    }

    private OpsEventCommandResponse inboxCommand(String stream, Long eventId, String action, InboxEvent inbox) {
        return new OpsEventCommandResponse(stream, eventId, action, "INBOX_EVENT", inbox.getEventId(), null,
                inbox.getHandlerName(), inbox.getStatus().name(), inbox.getManualSkip(), inbox.getSkipReason());
    }

    private ArchiveImpact archiveImpact(OpsEventCommandRequest request) {
        return request.archiveImpact() == null ? ArchiveImpact.NON_BLOCKING : request.archiveImpact();
    }

    private String skipReason(OpsEventCommandRequest request) {
        return hasText(request.skipReason()) ? request.skipReason() : request.reason();
    }

    private void requireText(String value, String message) {
        if (!hasText(value)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, message);
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private BusinessException unsupportedStream(String stream) {
        return new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported ops event stream: " + stream);
    }
}
