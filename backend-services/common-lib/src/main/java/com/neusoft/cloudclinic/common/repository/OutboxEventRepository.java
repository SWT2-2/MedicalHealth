package com.neusoft.cloudclinic.common.repository;

import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    Optional<OutboxEvent> findByEventId(String eventId);

    List<OutboxEvent> findByStatus(OutboxStatus status);

    List<OutboxEvent> findByStatusAndNextRetryAtBefore(OutboxStatus status, LocalDateTime before);

    boolean existsByEventId(String eventId);

    boolean existsByEventTypeAndAggregateIdAndStatusNot(String eventType, String aggregateId, OutboxStatus status);

    Optional<OutboxEvent> findFirstByEventTypeAndAggregateIdOrderByIdDesc(String eventType, String aggregateId);
}
