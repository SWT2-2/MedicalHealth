package com.neusoft.cloudclinic.gateway.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Mono;

@Component
public class SessionControlWebSocketHandler implements WebSocketHandler {

    private final SessionControlSessionRegistry registry;
    private final SessionControlHandshakeAuthenticator authenticator;
    private final ObjectMapper objectMapper;

    public SessionControlWebSocketHandler(SessionControlSessionRegistry registry,
            SessionControlHandshakeAuthenticator authenticator, ObjectMapper objectMapper) {
        this.registry = registry;
        this.authenticator = authenticator;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Void> handle(WebSocketSession session) {
        SessionControlHandshakeContext context;
        try {
            context = authenticator.authenticate(session);
        } catch (Exception ex) {
            return session.close(CloseStatus.POLICY_VIOLATION);
        }

        SessionControlSession registeredSession = new SessionControlSession(
                context.claims().accountId(),
                context.clientSessionId(),
                context.claims().activeRole(),
                context.claims().tenant(),
                context.claims().permissionsVersion(),
                context.claims().tokenVersion(),
                Instant.now(),
                context.traceId());
        registry.register(registeredSession);

        return session.send(session.receive()
                        .map(message -> toResponseMessage(session, message, registeredSession)))
                .doFinally(signalType -> registry.unregister(registeredSession));
    }

    private WebSocketMessage toResponseMessage(WebSocketSession session, WebSocketMessage message,
            SessionControlSession currentSession) {
        if (WebSocketMessage.Type.PING.equals(message.getType())) {
            return session.pongMessage(bufferFactory -> bufferFactory.wrap(new byte[0]));
        }
        if (!WebSocketMessage.Type.TEXT.equals(message.getType())) {
            return textMessage(session, errorMessage("UNSUPPORTED_MESSAGE", currentSession.traceId()));
        }
        try {
            SessionControlMessage incoming = objectMapper.readValue(message.getPayloadAsText(), SessionControlMessage.class);
            if ("PING".equalsIgnoreCase(incoming.getType())) {
                SessionControlMessage pong = new SessionControlMessage();
                pong.setType("PONG");
                pong.setMessageId(incoming.getMessageId());
                pong.setAccountId(currentSession.accountId());
                pong.setTraceId(currentSession.traceId());
                pong.setIssuedAt(Instant.now());
                return textMessage(session, pong);
            }
            return textMessage(session, errorMessage("UNKNOWN_TYPE", currentSession.traceId()));
        } catch (Exception ex) {
            return textMessage(session, errorMessage("INVALID_JSON", currentSession.traceId()));
        }
    }

    private SessionControlMessage errorMessage(String reason, String traceId) {
        SessionControlMessage error = new SessionControlMessage();
        error.setType("ERROR");
        error.setReason(reason);
        error.setTraceId(traceId);
        error.setIssuedAt(Instant.now());
        return error;
    }

    private WebSocketMessage textMessage(WebSocketSession session, SessionControlMessage message) {
        try {
            return session.textMessage(objectMapper.writeValueAsString(message));
        } catch (Exception ex) {
            return session.textMessage("{\"type\":\"ERROR\",\"reason\":\"SERIALIZATION_FAILED\"}");
        }
    }
}
