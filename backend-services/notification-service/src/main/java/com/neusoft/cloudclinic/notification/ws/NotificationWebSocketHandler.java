package com.neusoft.cloudclinic.notification.ws;

import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class NotificationWebSocketHandler extends TextWebSocketHandler {

    public static final String USER_ATTRIBUTE = "notificationUser";

    private final NotificationSessionRegistry sessionRegistry;

    public NotificationWebSocketHandler(NotificationSessionRegistry sessionRegistry) {
        this.sessionRegistry = sessionRegistry;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        CurrentUserInfo userInfo = (CurrentUserInfo) session.getAttributes().get(USER_ATTRIBUTE);
        if (userInfo != null) {
            sessionRegistry.register(NotificationSession.from(session, userInfo));
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        if ("PING".equalsIgnoreCase(message.getPayload())) {
            sessionRegistry.sendText(session, "{\"type\":\"PONG\"}");
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessionRegistry.unregister(session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
        sessionRegistry.unregister(session.getId());
        if (session.isOpen()) {
            session.close(CloseStatus.SERVER_ERROR);
        }
    }
}
