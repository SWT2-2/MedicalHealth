package com.neusoft.cloudclinic.catalog.dto;

public record ReleaseScheduleResponse(boolean released, String reason, ScheduleSnapshotResponse schedule) {
}
