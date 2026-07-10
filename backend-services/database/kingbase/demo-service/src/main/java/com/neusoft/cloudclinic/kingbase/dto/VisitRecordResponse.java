package com.neusoft.cloudclinic.kingbase.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record VisitRecordResponse(
        Long registrationId,
        String registrationNo,
        Long patientId,
        String patientNo,
        String realName,
        String phone,
        String chiefComplaint,
        String recommendedDepartment,
        String departmentName,
        String doctorName,
        LocalDateTime appointmentTime,
        String queueNo,
        BigDecimal registrationFee,
        String status,
        String paymentStatus,
        String remark
) {
}

