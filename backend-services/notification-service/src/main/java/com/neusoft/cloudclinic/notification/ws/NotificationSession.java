package com.neusoft.cloudclinic.notification.ws;

import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.notification.application.NotificationTopics;
import java.util.Set;
import org.springframework.web.socket.WebSocketSession;

public record NotificationSession(
        WebSocketSession session,
        CurrentUserInfo user,
        Set<String> topics) {

    static NotificationSession from(WebSocketSession session, CurrentUserInfo user) {
        return new NotificationSession(session, user, NotificationTopics.forUser(user));
    }
}
