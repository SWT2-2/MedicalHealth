package com.neusoft.cloudclinic.catalog.dto;

import java.util.List;

public record ScheduleSuggestionApplyRequest(String applyReason, List<Long> itemIds, Boolean applyAll) {
}
