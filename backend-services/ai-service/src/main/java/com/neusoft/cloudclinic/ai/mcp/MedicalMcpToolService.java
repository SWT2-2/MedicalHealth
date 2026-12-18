package com.neusoft.cloudclinic.ai.mcp;

import com.neusoft.cloudclinic.ai.application.ClinicalRuleService;
import com.neusoft.cloudclinic.ai.application.ClinicalRuleService.ClinicalRuleDefinition;
import com.neusoft.cloudclinic.ai.application.DrugSafetyRuleService;
import com.neusoft.cloudclinic.ai.application.DrugSafetyRuleService.DrugSafetyFinding;
import com.neusoft.cloudclinic.ai.application.DrugSafetyRuleService.MedicationItem;
import com.neusoft.cloudclinic.ai.client.AiCatalogClient;
import com.neusoft.cloudclinic.ai.domain.DrugRiskLevel;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

/**
 * Read-only medical tools published through the Spring AI MCP server.
 *
 * <p>Every tool is a thin wrapper around a capability the ai-service already owns: none of them
 * writes to the HIS, so no MCP client can mutate patient, prescription or catalog state. Tool
 * arguments are treated as untrusted external input.</p>
 *
 * <p>The drug interaction tool deliberately accepts no allergy history. Allergy checking requires
 * the HIS patient master record, which is only trustworthy server side; an external caller could
 * otherwise claim "no known allergy" and silently suppress an allergy warning. The tool therefore
 * runs the DDI rules only and always attaches {@link #DDI_ONLY_NOTICE} to its result.</p>
 */
@Service
public class MedicalMcpToolService {

    /** Always attached to a DDI result so it is never read as a full allergy check. */
    public static final String DDI_ONLY_NOTICE =
            "仅执行药品相互作用 DDI 检查，患者过敏史须以 HIS 患者主档服务端核对为准";

    /** Returned when both medicine lists are empty, so "0 findings" is never misread as "cleared". */
    public static final String EMPTY_INPUT_NOTICE =
            "未收到 medicineCodes 或 genericNames，未执行药品相互作用检查；请至少提供一个药品编码或通用名";

    private static final int DEFAULT_SEARCH_LIMIT = 10;

    private final AiCatalogClient aiCatalogClient;
    private final DrugSafetyRuleService drugSafetyRuleService;
    private final ClinicalRuleService clinicalRuleService;

    public MedicalMcpToolService(AiCatalogClient aiCatalogClient, DrugSafetyRuleService drugSafetyRuleService,
            ClinicalRuleService clinicalRuleService) {
        this.aiCatalogClient = aiCatalogClient;
        this.drugSafetyRuleService = drugSafetyRuleService;
        this.clinicalRuleService = clinicalRuleService;
    }

    @Tool(description = "查询医院所有启用科室列表")
    public Map<String, Object> listDepartments() {
        List<AiCatalogClient.Department> departments =
                aiCatalogClient.listDepartments(ServiceTokenProvider.resolveTraceId(null));
        List<AiCatalogClient.Department> safeDepartments = departments == null ? List.of() : departments;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", safeDepartments.size());
        result.put("departments", safeDepartments);
        return result;
    }

    @Tool(description = "按关键词检索药品目录（只读），可按剂型过滤并限制返回条数")
    public Map<String, Object> searchMedicines(
            @ToolParam(description = "药品名称或通用名关键词") String keyword,
            @ToolParam(description = "剂型过滤，可选", required = false) String dosageForm,
            @ToolParam(description = "返回条数上限，默认10", required = false) Integer limit) {
        String normalizedKeyword = trimToNull(keyword);
        String normalizedDosageForm = trimToNull(dosageForm);
        Integer effectiveLimit = limit == null ? DEFAULT_SEARCH_LIMIT : limit;
        List<AiCatalogClient.Medicine> medicines = aiCatalogClient.searchMedicines(normalizedKeyword,
                normalizedDosageForm, effectiveLimit, ServiceTokenProvider.resolveTraceId(null));
        List<AiCatalogClient.Medicine> safeMedicines = medicines == null ? List.of() : medicines;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", safeMedicines.size());
        result.put("keyword", normalizedKeyword);
        result.put("dosageForm", normalizedDosageForm);
        result.put("limit", effectiveLimit);
        result.put("medicines", safeMedicines);
        return result;
    }

    /**
     * Runs the enabled drug-drug interaction rules only. {@code medicineCodes} and
     * {@code genericNames} are each turned into their own {@link MedicationItem} (exactly like
     * {@code PrescriptionAgentService.requestedMedicationItems}); they are never crossed into a
     * fabricated code/name pair, and the allergy history is always {@code null} here.
     */
    @Tool(description = "仅执行已启用的药品相互作用(DDI)规则检查，不校验患者过敏史")
    public Map<String, Object> checkDrugInteractions(
            @ToolParam(description = "药品编码列表", required = false) List<String> medicineCodes,
            @ToolParam(description = "药品通用名列表", required = false) List<String> genericNames) {
        List<MedicationItem> items = requestedMedicationItems(medicineCodes, genericNames);
        List<DrugSafetyFinding> findings = items.isEmpty()
                ? List.of()
                : drugSafetyRuleService.checkMedications(items, null);
        DrugRiskLevel highestRisk = drugSafetyRuleService.highestRisk(findings);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("checkedCount", items.size());
        result.put("findingCount", findings.size());
        result.put("riskLevel", highestRisk.name());
        result.put("highRisk", isHighRisk(highestRisk));
        result.put("findings", findings);
        // This tool never inspects the patient master record, so the flag is always false and the
        // notice explains why the caller still has to verify the allergy history.
        result.put("allergyHistoryChecked", false);
        result.put("scopeNotice", DDI_ONLY_NOTICE);
        if (items.isEmpty()) {
            result.put("message", EMPTY_INPUT_NOTICE);
        }
        return result;
    }

    @Tool(description = "按编码解析临床诊疗规范定义（只读）")
    public Map<String, Object> resolveClinicalRule(
            @ToolParam(description = "临床诊疗规范编码，如 URI_OUTPATIENT") String ruleCode) {
        ClinicalRuleDefinition definition = clinicalRuleService.resolve(ruleCode);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ruleCode", definition.ruleCode());
        result.put("version", definition.version());
        result.put("name", definition.name());
        result.put("requiredFields", definition.requiredFields());
        result.put("workflowSteps", definition.workflowSteps());
        result.put("promptFragment", definition.promptFragment());
        result.put("enabled", definition.enabled());
        return result;
    }

    private List<MedicationItem> requestedMedicationItems(List<String> medicineCodes, List<String> genericNames) {
        List<MedicationItem> items = new ArrayList<>();
        for (String code : usableValues(medicineCodes)) {
            items.add(new MedicationItem(code, null));
        }
        for (String genericName : usableValues(genericNames)) {
            items.add(new MedicationItem(null, genericName));
        }
        return items;
    }

    /** Same normalization as {@code PrescriptionAgentService.stringList}: trim and drop blanks. */
    private List<String> usableValues(Collection<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<String> usable = new ArrayList<>();
        for (String value : values) {
            String normalized = trimToNull(value);
            if (normalized != null) {
                usable.add(normalized);
            }
        }
        return usable;
    }

    private boolean isHighRisk(DrugRiskLevel riskLevel) {
        return riskLevel != null && riskLevel.rank() >= DrugRiskLevel.HIGH.rank();
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}