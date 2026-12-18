package com.neusoft.cloudclinic.notification.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.notification.dto.NotificationWebSocketMessage;
import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

@Component
public class NotificationSessionRegistry {

    private final Map<String, NotificationSession> sessions = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;

    public NotificationSessionRegistry(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void register(NotificationSession session) {
        sessions.put(session.session().getId(), session);
    }

    public void unregister(String sessionId) {
        sessions.remove(sessionId);
    }

    public int push(List<String> topics, NotificationWebSocketMessage message) {
        String payload = write(message);
        int delivered = 0;
        for (NotificationSession notificationSession : sessions.values()) {
            if (matches(notificationSession, topics) && sendText(notificationSession.session(), payload)) {
                delivered++;
            }
        }
        return delivered;
    }

    public int size() {
        return sessions.size();
    }

    Collection<NotificationSession> sessions() {
        return sessions.values();
    }

    private boolean matches(NotificationSession session, List<String> topics) {
        return topics.stream().anyMatch(session.topics()::contains);
    }

    public boolean sendText(WebSocketSession session, String payload) {
        synchronized (session) {
            if (!session.isOpen()) {
                unregister(session.getId());
                return false;
            }
            try {
                session.sendMessage(new TextMessage(payload));
                return true;
            } catch (IOException e) {
                unregister(session.getId());
                return false;
            }
        }
    }

    private String write(NotificationWebSocketMessage message) {
        try {
            return objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("notification websocket message serialize failed", e);
        }
    }
}
