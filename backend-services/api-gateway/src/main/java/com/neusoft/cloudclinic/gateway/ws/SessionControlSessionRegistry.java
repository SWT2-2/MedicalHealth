package com.neusoft.cloudclinic.gateway.ws;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class SessionControlSessionRegistry {

    private final ConcurrentHashMap<String, SessionControlSession> sessions = new ConcurrentHashMap<>();

    public void register(SessionControlSession session) {
        sessions.put(key(session.accountId(), session.clientSessionId()), session);
    }

    public void unregister(Long accountId, String clientSessionId) {
        sessions.remove(key(accountId, clientSessionId));
    }

    public void unregister(SessionControlSession session) {
        if (session == null) {
            return;
        }
        sessions.remove(key(session.accountId(), session.clientSessionId()), session);
    }

    public Optional<SessionControlSession> find(Long accountId, String clientSessionId) {
        return Optional.ofNullable(sessions.get(key(accountId, clientSessionId)));
    }

    public List<SessionControlSession> findByAccountId(Long accountId) {
        return sessions.values()
                .stream()
                .filter(session -> session.accountId().equals(accountId))
                .toList();
    }

    public int size() {
        return sessions.size();
    }

    private String key(Long accountId, String clientSessionId) {
        return accountId + ":" + clientSessionId;
    }
}
