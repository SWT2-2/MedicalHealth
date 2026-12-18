package com.neusoft.cloudclinic.notification.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

class NotificationWebSocketHandlerTest {

    @Test
    void pingUsesSessionRegistrySendTextForPong() throws Exception {
        NotificationSessionRegistry registry = mock(NotificationSessionRegistry.class);
        NotificationWebSocketHandler handler = new NotificationWebSocketHandler(registry);
        WebSocketSession session = mock(WebSocketSession.class);

        handler.handleTextMessage(session, new TextMessage("PING"));

        verify(registry).sendText(session, "{\"type\":\"PONG\"}");
        verify(session, never()).sendMessage(any());
    }

    @Test
    void pingAndPushBothReachTheSameSessionThroughSerializedSend() throws Exception {
        NotificationSessionRegistry registry = new NotificationSessionRegistry(new ObjectMapper());
        NotificationWebSocketHandler handler = new NotificationWebSocketHandler(registry);
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("session-ping");
        when(session.isOpen()).thenReturn(true);
        CurrentUserInfo user = new CurrentUserInfo(7L, "DOCTOR", Set.of("DOCTOR"),
                null, null, null, null, "tenant", 0L, 0L);
        registry.register(new NotificationSession(session, user, Set.of("user:7")));

        handler.handleTextMessage(session, new TextMessage("PING"));
        int delivered = registry.push(List.of("user:7"),
                new com.neusoft.cloudclinic.notification.dto.NotificationWebSocketMessage(
                        "NOTIFICATION", null, List.of("user:7")));

        assertThat(delivered).isEqualTo(1);
        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session, org.mockito.Mockito.times(2)).sendMessage(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(TextMessage::getPayload)
                .anyMatch("{\"type\":\"PONG\"}"::equals)
                .anyMatch(payload -> payload.contains("\"type\":\"NOTIFICATION\""));
    }
}
