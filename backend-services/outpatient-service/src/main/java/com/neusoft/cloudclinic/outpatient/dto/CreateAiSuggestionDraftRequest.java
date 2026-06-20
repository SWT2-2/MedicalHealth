package com.neusoft.cloudclinic.outpatient.dto;

import com.neusoft.cloudclinic.outpatient.domain.SuggestionType;
import jakarta.validation.constraints.NotNull;

public record CreateAiSuggestionDraftRequest(@NotNull SuggestionType suggestionType,
        String contentJson, String source) {
}
