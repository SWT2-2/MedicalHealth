package com.neusoft.cloudclinic.ai.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiCallStatus;
import com.neusoft.cloudclinic.ai.domain.AiInteractionRecord;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.domain.PromptTemplateDefinition;
import com.neusoft.cloudclinic.ai.repository.AiInteractionRecordRepository;
import com.neusoft.cloudclinic.ai.repository.PromptTemplateDefinitionRepository;
import com.neusoft.cloudclinic.ai.tool.ToolCallTrace;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Persistence support shared by every Phase 3 AI agent.
 *
 * <p>It owns the complete {@code ai_interaction_record} lifecycle (record number, prompt version,
 * mode, status, input/result snapshots and the metadata carrying {@code toolCalls[]},
 * {@code pendingActionId} and {@code clinicalRuleCode}) plus read access to the active
 * {@link PromptTemplateDefinition} of a scenario. Agents must not duplicate this logic so that all
 * three Phase 3 sub-systems stay auditable in exactly the same shape.</p>
 */
@Component
public class AiAgentRecordSupport {

    public static final String METADATA_TOOL_CALLS = "toolCalls";
    public static final String METADATA_PENDING_ACTION_ID = "pendingActionId";
    public static final String METADATA_CLINICAL_RULE_CODE = "clinicalRuleCode";

    private static final int RECORD_NO_RANDOM_LENGTH = 29;

    private final AiInteractionRecordRepository recordRepository;
    private final PromptTemplateDefinitionRepository templateRepository;
    private final ObjectMapper objectMapper;

    public AiAgentRecordSupport(AiInteractionRecordRepository recordRepository,
            PromptTemplateDefinitionRepository templateRepository, ObjectMapper objectMapper) {
        this.recordRepository = recordRepository;
        this.templateRepository = templateRepository;
        // Audit records must keep explicit JSON nulls for the mandatory metadata keys
        // (toolCalls[], pendingActionId, clinicalRuleCode) even when a flow has no pending action
        // or no clinical rule, so the persistence snapshot always has the same shape.
        this.objectMapper = objectMapper.copy()
                .setSerializationInclusion(JsonInclude.Include.ALWAYS);
    }

    /** Everything an agent contributes to one interaction record. */
    public record AiAgentRecordDraft(
            AiScenario scenario,
            String businessType,
            String businessId,
            Long patientId,
            Long operatorStaffId,
            String promptVersion,
            AiCallMode mode,
            AiCallStatus status,
            Map<String, Object> inputSnapshot,
            Map<String, Object> result,
            List<String> warnings,
            Map<String, Object> metadata,
            List<ToolCallTrace> toolCalls,
            String pendingActionId,
            String clinicalRuleCode,
            boolean ragHit,
            String ragSummary
    ) {
        public AiAgentRecordDraft {
            inputSnapshot = inputSnapshot == null ? Map.of() : inputSnapshot;
            result = result == null ? Map.of() : result;
            warnings = warnings == null ? List.of() : warnings;
            metadata = metadata == null ? Map.of() : metadata;
            toolCalls = toolCalls == null ? List.of() : toolCalls;
        }
    }

    public PromptTemplateDefinition requireActiveTemplate(AiScenario scenario) {
        if (scenario == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "AI scenario is required");
        }
        return templateRepository.findFirstByScenarioAndActiveTrueOrderByIdDesc(scenario)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        "active prompt template not found for scenario " + scenario.name()));
    }

    public AiInteractionRecord createRecord(AiAgentRecordDraft draft) {
        if (draft == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "agent record draft is required");
        }
        AiInteractionRecord record = new AiInteractionRecord();
        record.setRecordNo(nextRecordNo());
        applyDraft(record, draft);
        return recordRepository.save(record);
    }

    public AiInteractionRecord updateRecord(AiInteractionRecord record, AiAgentRecordDraft draft) {
        if (record == null || draft == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "agent record and draft are required");
        }
        applyDraft(record, draft);
        return recordRepository.save(record);
    }

    public String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "AI agent record serialization failed");
        }
    }

    private void applyDraft(AiInteractionRecord record, AiAgentRecordDraft draft) {
        if (draft.scenario() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "agent record scenario is required");
        }
        record.setScenario(draft.scenario());
        record.setBusinessType(blankToNull(draft.businessType()));
        record.setBusinessId(blankToNull(draft.businessId()));
        record.setPatientId(draft.patientId());
        record.setOperatorStaffId(draft.operatorStaffId());
        String promptVersion = blankToNull(draft.promptVersion());
        record.setPromptVersion(promptVersion == null ? "unknown" : promptVersion);
        record.setMode(draft.mode() == null ? AiCallMode.DEGRADED : draft.mode());
        record.setStatus(draft.status() == null ? AiCallStatus.FAILED : draft.status());
        record.setInputSnapshot(write(draft.inputSnapshot()));
        record.setResultJson(write(draft.result()));
        record.setWarningJson(write(draft.warnings()));

        Map<String, Object> metadata = new LinkedHashMap<>(draft.metadata());
        metadata.put(METADATA_TOOL_CALLS, draft.toolCalls());
        metadata.put(METADATA_PENDING_ACTION_ID, blankToNull(draft.pendingActionId()));
        metadata.put(METADATA_CLINICAL_RULE_CODE, blankToNull(draft.clinicalRuleCode()));
        metadata.put("scenario", draft.scenario().name());
        metadata.put("promptVersion", record.getPromptVersion());
        record.setMetadataJson(write(metadata));
        record.setRagHit(draft.ragHit());
        record.setRagSummary(blankToNull(draft.ragSummary()));
        record.setCompletedAt(LocalDateTime.now());
    }

    private String nextRecordNo() {
        return "AIR" + UUID.randomUUID().toString().replace("-", "")
                .substring(0, RECORD_NO_RANDOM_LENGTH);
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
