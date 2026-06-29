package com.neusoft.cloudclinic.notification.ws;

import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.web.socket.WebSocketSession;

public record NotificationSession(
        WebSocketSession session,
        CurrentUserInfo user,
        Set<String> topics) {

    static NotificationSession from(WebSocketSession session, CurrentUserInfo user) {
        Set<String> topics = new LinkedHashSet<>();
        topics.add("user:" + user.getAccountId());
        if ("PATIENT".equals(user.getActiveRole()) && user.getPatientId() != null) {
            topics.add("patient:" + user.getPatientId());
        }
        if (user.getRoles() != null) {
            user.getRoles().forEach(role -> {
                if (role != null && !role.isBlank()) {
                    String normalizedRole = role.trim();
                    if (!("PATIENT".equals(normalizedRole) && user.getPatientId() != null)) {
                        topics.add("role:" + normalizedRole);
                    }
                }
            });
        }
        if (user.getActiveRole() != null && !user.getActiveRole().isBlank()) {
            String normalizedRole = user.getActiveRole().trim();
            if (!("PATIENT".equals(normalizedRole) && user.getPatientId() != null)) {
                topics.add("role:" + normalizedRole);
            }
        }
        if (user.getDepartmentId() != null) {
            topics.add("department:" + user.getDepartmentId());
        }
        return new NotificationSession(session, user, topics);
    }
}
