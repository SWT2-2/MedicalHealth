package com.neusoft.cloudclinic.catalog.dto;

import java.util.List;

public record ScheduleSuggestionConflictResponse(Long draftId, int totalItemCount, int conflictCount,
        int applicableItemCount, List<ScheduleSuggestionItemResponse> conflicts) {
}
