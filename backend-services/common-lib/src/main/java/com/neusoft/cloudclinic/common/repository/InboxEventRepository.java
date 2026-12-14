package com.neusoft.cloudclinic.common.repository;

import com.neusoft.cloudclinic.common.domain.InboxEvent;
import com.neusoft.cloudclinic.common.domain.InboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface InboxEventRepository extends JpaRepository<InboxEvent, Long> {

    Optional<InboxEvent> findByEventId(String eventId);

    List<InboxEvent> findAllByEventId(String eventId);

    Optional<InboxEvent> findByEventIdAndHandlerName(String eventId, String handlerName);

    boolean existsByEventId(String eventId);

    boolean existsByEventIdAndHandlerName(String eventId, String handlerName);

    List<InboxEvent> findByStatus(InboxStatus status);

    List<InboxEvent> findByStatusAndRetryCountLessThan(InboxStatus status, int maxRetryCount);
}
