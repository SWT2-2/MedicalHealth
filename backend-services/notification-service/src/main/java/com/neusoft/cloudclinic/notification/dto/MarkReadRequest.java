package com.neusoft.cloudclinic.notification.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public record MarkReadRequest(@NotEmpty List<@NotNull Long> notificationIds) {
}
