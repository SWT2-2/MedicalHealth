package com.neusoft.cloudclinic.registration.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ReserveCatalogScheduleResult(Boolean reserved, String unavailableReason, CatalogScheduleSnapshot schedule) {
}
