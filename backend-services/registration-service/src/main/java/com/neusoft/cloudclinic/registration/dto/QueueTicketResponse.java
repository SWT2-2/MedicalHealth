package com.neusoft.cloudclinic.registration.dto;

import com.neusoft.cloudclinic.registration.domain.QueueTicketStatus;

import java.time.LocalDate;

public record QueueTicketResponse(
        Long id,
        Long registrationId,
        Long patientId,
        String patientName,
        Long departmentId,
        String departmentName,
        Long doctorProfileId,
        String doctorName,
        LocalDate appointmentDate,
        Integer queueNo,
        String ticketNo,
        QueueTicketStatus status,
        Long version) {
}
