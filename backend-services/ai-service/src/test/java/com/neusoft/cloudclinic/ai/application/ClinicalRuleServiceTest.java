package com.neusoft.cloudclinic.ai.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.application.ClinicalRuleService.ClinicalRuleDefinition;
import com.neusoft.cloudclinic.ai.domain.AiClinicalRule;
import com.neusoft.cloudclinic.ai.repository.AiClinicalRuleRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ClinicalRuleServiceTest {

    private final AiClinicalRuleRepository repository = mock(AiClinicalRuleRepository.class);
    private final ClinicalRuleService service = new ClinicalRuleService(repository, new ObjectMapper());
    private final List<AiClinicalRule> seedRules = List.of(
            rule("OUTPATIENT_FIRST_VISIT", "v1", "门诊初诊诊疗规则",
                    "[\"chiefComplaint\",\"presentIllness\",\"pastHistory\",\"physicalExam\","
                            + "\"auxiliaryExamSummary\",\"treatmentSummary\",\"diagnosis\",\"treatmentAdvice\"]",
                    "[\"采集主诉与现病史\",\"核对既往史与过敏史\",\"完成体格检查\",\"按适应证开立检查检验\","
                            + "\"形成初步诊断\",\"生成治疗方案与处方草案\",\"医生确认病历后归档\"]"),
            rule("FOLLOW_UP_VISIT", "v1", "门诊复诊诊疗规则",
                    "[\"chiefComplaint\",\"presentIllness\",\"pastHistory\",\"physicalExam\","
                            + "\"auxiliaryExamSummary\",\"diagnosis\",\"treatmentAdvice\"]",
                    "[\"对比上次就诊记录\",\"评估症状与体征变化\",\"复核检查检验结果\","
                            + "\"评估原治疗方案疗效与不良反应\",\"调整诊断与治疗方案\",\"安排随访计划\"]"),
            rule("CHRONIC_DISEASE_MANAGEMENT", "v1", "慢性病管理诊疗规则",
                    "[\"chiefComplaint\",\"pastHistory\",\"physicalExam\",\"auxiliaryExamSummary\","
                            + "\"diagnosis\",\"treatmentAdvice\"]",
                    "[\"评估慢病控制指标\",\"核对长期用药依从性\",\"筛查药物不良反应与相互作用\","
                            + "\"进行生活方式干预指导\",\"调整长期治疗方案\",\"制定随访与复查计划\"]"));

    @BeforeEach
    void stubRules() {
        for (AiClinicalRule rule : seedRules) {
            when(repository.findByRuleCode(rule.getRuleCode())).thenReturn(Optional.of(rule));
        }
        when(repository.findByEnabledTrueOrderByRuleCodeAsc()).thenReturn(seedRules);
    }

    @Test
    void resolvesAllThreeStandardClinicalRules() {
        ClinicalRuleDefinition firstVisit = service.resolve("OUTPATIENT_FIRST_VISIT");
        assertThat(firstVisit.ruleCode()).isEqualTo("OUTPATIENT_FIRST_VISIT");
        assertThat(firstVisit.version()).isEqualTo("v1");
        assertThat(firstVisit.name()).isEqualTo("门诊初诊诊疗规则");
        assertThat(firstVisit.requiredFields()).containsExactly("chiefComplaint", "presentIllness", "pastHistory",
                "physicalExam", "auxiliaryExamSummary", "treatmentSummary", "diagnosis", "treatmentAdvice");
        assertThat(firstVisit.workflowSteps()).hasSize(7).first().isEqualTo("采集主诉与现病史");
        assertThat(firstVisit.promptFragment()).contains("门诊初诊诊疗规则");
        assertThat(firstVisit.enabled()).isTrue();

        ClinicalRuleDefinition followUp = service.resolve("FOLLOW_UP_VISIT");
        assertThat(followUp.requiredFields()).doesNotContain("treatmentSummary")
                .contains("diagnosis", "treatmentAdvice");
        assertThat(followUp.workflowSteps()).startsWith("对比上次就诊记录").hasSize(6);

        ClinicalRuleDefinition chronic = service.resolve("CHRONIC_DISEASE_MANAGEMENT");
        assertThat(chronic.requiredFields()).containsExactly("chiefComplaint", "pastHistory", "physicalExam",
                "auxiliaryExamSummary", "diagnosis", "treatmentAdvice");
        assertThat(chronic.workflowSteps()).contains("筛查药物不良反应与相互作用", "制定随访与复查计划")
                .hasSize(6);

        assertThat(service.listEnabledRules()).hasSize(3)
                .extracting(ClinicalRuleDefinition::ruleCode)
                .containsExactlyInAnyOrder("OUTPATIENT_FIRST_VISIT", "FOLLOW_UP_VISIT",
                        "CHRONIC_DISEASE_MANAGEMENT");
    }

    @Test
    void rejectsMissingDisabledAndBlankRuleCodes() {
        assertThatThrownBy(() -> service.resolve("UNKNOWN_RULE"))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
                    assertThat(ex.getErrorCode().httpStatus().value()).isEqualTo(404);
                });
        assertThatThrownBy(() -> service.resolve(" "))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));

        AiClinicalRule disabled = rule("DISABLED_RULE", "v1", "停用规则", "[]", "[]");
        disabled.setEnabled(false);
        when(repository.findByRuleCode("DISABLED_RULE")).thenReturn(Optional.of(disabled));
        assertThatThrownBy(() -> service.resolve("DISABLED_RULE"))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT);
                    assertThat(ex.getErrorCode().httpStatus().value()).isEqualTo(409);
                    assertThat(ex.getDetailMessage()).contains("DISABLED_RULE");
                });
    }

    private AiClinicalRule rule(String ruleCode, String version, String name, String requiredFieldsJson,
            String workflowStepsJson) {
        AiClinicalRule rule = new AiClinicalRule();
        rule.setRuleCode(ruleCode);
        rule.setVersion(version);
        rule.setName(name);
        rule.setRequiredFieldsJson(requiredFieldsJson);
        rule.setWorkflowStepsJson(workflowStepsJson);
        rule.setPromptFragment("依据" + name + "执行诊疗流程。");
        rule.setEnabled(true);
        return rule;
    }
}
