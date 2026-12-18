package com.neusoft.cloudclinic.ai.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.domain.AiClinicalRule;
import com.neusoft.cloudclinic.ai.repository.AiClinicalRuleRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClinicalRuleService {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };

    public record ClinicalRuleDefinition(
            String ruleCode,
            String version,
            String name,
            List<String> requiredFields,
            List<String> workflowSteps,
            String promptFragment,
            boolean enabled
    ) {
    }

    private final AiClinicalRuleRepository clinicalRuleRepository;
    private final ObjectMapper objectMapper;

    public ClinicalRuleService(AiClinicalRuleRepository clinicalRuleRepository, ObjectMapper objectMapper) {
        this.clinicalRuleRepository = clinicalRuleRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public ClinicalRuleDefinition resolve(String ruleCode) {
        if (ruleCode == null || ruleCode.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "clinical ruleCode is required");
        }
        String normalized = ruleCode.trim();
        AiClinicalRule rule = clinicalRuleRepository.findByRuleCode(normalized)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "clinical rule not found: " + normalized));
        if (!rule.isEnabled()) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "clinical rule is disabled: " + normalized);
        }
        return toDefinition(rule);
    }

    @Transactional(readOnly = true)
    public List<ClinicalRuleDefinition> listEnabledRules() {
        return clinicalRuleRepository.findByEnabledTrueOrderByRuleCodeAsc().stream()
                .map(this::toDefinition)
                .toList();
    }

    private ClinicalRuleDefinition toDefinition(AiClinicalRule rule) {
        List<String> requiredFields = parseStringList(rule.getRequiredFieldsJson(), "required_fields_json");
        List<String> workflowSteps = parseStringList(rule.getWorkflowStepsJson(), "workflow_steps_json");
        return new ClinicalRuleDefinition(rule.getRuleCode(), rule.getVersion(), rule.getName(),
                requiredFields, workflowSteps, rule.getPromptFragment(), rule.isEnabled());
    }

    private List<String> parseStringList(String json, String fieldName) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> parsed = objectMapper.readValue(json, STRING_LIST_TYPE);
            return parsed == null ? List.of() : List.copyOf(parsed);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR,
                    "clinical rule " + fieldName + " is not a valid JSON string array");
        }
    }
}
