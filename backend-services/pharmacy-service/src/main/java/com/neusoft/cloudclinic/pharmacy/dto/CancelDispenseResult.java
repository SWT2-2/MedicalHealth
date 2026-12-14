package com.neusoft.cloudclinic.pharmacy.dto;

public record CancelDispenseResult(boolean cancelled, boolean alreadyDispensed, boolean returnTaskCreated,
        String dispenseStatus, String message) {
}
