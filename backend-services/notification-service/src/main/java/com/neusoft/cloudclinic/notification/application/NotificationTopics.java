package com.neusoft.cloudclinic.notification.application;

import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Single source of truth for notification topic names. The REST pull API and the WebSocket
 * subscription must build exactly the same set, otherwise a notification is persisted but never
 * pushed to an already-connected client.
 */
public final class NotificationTopics {

    private NotificationTopics() {
    }

    public static Set<String> forUser(CurrentUserInfo user) {
        Set<String> topics = new LinkedHashSet<>();
        if (user == null) {
            return topics;
        }
        if (user.getAccountId() != null) {
            topics.add("user:" + user.getAccountId());
        }
        if ("PATIENT".equals(user.getActiveRole()) && user.getPatientId() != null) {
            topics.add("patient:" + user.getPatientId());
        }
        if (user.getRoles() != null) {
            user.getRoles().forEach(role -> addRoleTopics(topics, role, user));
        }
        addRoleTopics(topics, user.getActiveRole(), user);
        if (user.getDepartmentId() != null) {
            topics.add("department:" + user.getDepartmentId());
        }
        if (user.getStaffId() != null) {
            topics.add("staff:" + user.getStaffId());
        }
        return topics;
    }

    public static String roleDepartment(String role, Long departmentId) {
        return "role:" + role.trim() + ":department:" + departmentId;
    }

    private static void addRoleTopics(Set<String> topics, String role, CurrentUserInfo user) {
        if (role == null || role.isBlank()) {
            return;
        }
        String normalizedRole = role.trim();
        if ("PATIENT".equals(normalizedRole) && user.getPatientId() != null) {
            return;
        }
        topics.add("role:" + normalizedRole);
        if (user.getDepartmentId() != null) {
            topics.add(roleDepartment(normalizedRole, user.getDepartmentId()));
        }
    }
}
