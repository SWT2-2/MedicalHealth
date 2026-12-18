package com.neusoft.cloudclinic.notification.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.notification.dto.NotificationWebSocketMessage;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

class NotificationSessionRegistryTest {

    @Test
    void sendTextRejectsClosedSessionWithoutSending() throws Exception {
        NotificationSessionRegistry registry = new NotificationSessionRegistry(new ObjectMapper());
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("closed-session");
        when(session.isOpen()).thenReturn(false);

        boolean sent = registry.sendText(session, "{\"type\":\"PONG\"}");

        assertThat(sent).isFalse();
        verify(session, never()).sendMessage(any());
    }

    @Test
    void concurrentPushAndPongAreSerializedOnTheWebSocketSession() throws Exception {
        NotificationSessionRegistry registry = new NotificationSessionRegistry(new ObjectMapper());
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("session-1");
        when(session.isOpen()).thenReturn(true);

        AtomicInteger activeSends = new AtomicInteger();
        AtomicInteger maxConcurrentSends = new AtomicInteger();
        Queue<String> payloads = new ConcurrentLinkedQueue<>();
        doAnswer(invocation -> {
            TextMessage message = invocation.getArgument(0);
            int active = activeSends.incrementAndGet();
            maxConcurrentSends.accumulateAndGet(active, Math::max);
            try {
                payloads.add(message.getPayload());
                Thread.sleep(50L);
            } finally {
                activeSends.decrementAndGet();
            }
            return null;
        }).when(session).sendMessage(any(TextMessage.class));

        CurrentUserInfo user = new CurrentUserInfo(7L, "DOCTOR", Set.of("DOCTOR"),
                null, null, null, null, "tenant", 0L, 0L);
        registry.register(new NotificationSession(session, user, Set.of("user:7")));
        NotificationWebSocketMessage notification = new NotificationWebSocketMessage(
                "NOTIFICATION", null, List.of("user:7"));

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Integer> pushFuture = executor.submit(() -> {
                ready.countDown();
                assertThat(start.await(2, TimeUnit.SECONDS)).isTrue();
                return registry.push(List.of("user:7"), notification);
            });
            Future<Boolean> pongFuture = executor.submit(() -> {
                ready.countDown();
                assertThat(start.await(2, TimeUnit.SECONDS)).isTrue();
                return registry.sendText(session, "{\"type\":\"PONG\"}");
            });
            assertThat(ready.await(2, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            assertThat(pushFuture.get(3, TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(pongFuture.get(3, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
        }

        assertThat(maxConcurrentSends.get()).isEqualTo(1);
        assertThat(payloads).hasSize(2);
        assertThat(payloads).contains("{\"type\":\"PONG\"}");
        assertThat(payloads).anyMatch(payload -> payload.contains("\"type\":\"NOTIFICATION\""));
        ArgumentCaptor<TextMessage> ignored = ArgumentCaptor.forClass(TextMessage.class);
        verify(session, org.mockito.Mockito.times(2)).sendMessage(ignored.capture());
    }
}
