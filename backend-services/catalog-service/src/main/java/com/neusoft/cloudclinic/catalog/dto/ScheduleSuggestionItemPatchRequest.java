package com.neusoft.cloudclinic.catalog.dto;

import com.neusoft.cloudclinic.catalog.domain.ScheduleTimeSlot;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDate;

public record ScheduleSuggestionItemPatchRequest(Long doctorProfileId, LocalDate scheduleDate,
        ScheduleTimeSlot timeSlot, @Positive Integer totalQuota, BigDecimal registrationFee, Boolean excluded,
        String aiReason) {
}
