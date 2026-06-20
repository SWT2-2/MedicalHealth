package com.neusoft.cloudclinic.catalog.dto;

import com.neusoft.cloudclinic.catalog.domain.ScheduleTimeSlot;
import com.neusoft.cloudclinic.catalog.domain.ScheduleSuggestionItemStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

public record ScheduleSuggestionItemResponse(Long id, Long doctorProfileId, Long staffId, String doctorName,
        Long departmentId, String departmentName, LocalDate scheduleDate, ScheduleTimeSlot timeSlot,
        Integer totalQuota, BigDecimal registrationFee, Long appliedScheduleId,
        ScheduleSuggestionItemStatus itemStatus, String conflictReason, String aiReason) {
}
