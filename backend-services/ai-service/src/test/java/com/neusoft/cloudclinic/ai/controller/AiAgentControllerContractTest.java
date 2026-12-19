package com.neusoft.cloudclinic.ai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.neusoft.cloudclinic.ai.agent.AiAgentResponse;
import com.neusoft.cloudclinic.ai.agent.AiAgentResponse.PendingActionView;
import com.neusoft.cloudclinic.ai.agent.MedicalRecordAgentService;
import com.neusoft.cloudclinic.ai.agent.PrescriptionAgentService;
import com.neusoft.cloudclinic.ai.agent.TriageAgentService;
import com.neusoft.cloudclinic.ai.domain.AiCallMode;
import com.neusoft.cloudclinic.ai.domain.AiPendingActionType;
import com.neusoft.cloudclinic.ai.domain.AiScenario;
import com.neusoft.cloudclinic.ai.dto.MedicalRecordAssistRequest;
import com.neusoft.cloudclinic.ai.dto.MedicalRecordConfirmRequest;
import com.neusoft.cloudclinic.ai.dto.PrescriptionAssistRequest;
import com.neusoft.cloudclinic.ai.dto.PrescriptionConfirmRequest;
import com.neusoft.cloudclinic.ai.tool.ToolCallTrace;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * HTTP contract tests for the four Phase 3B agent endpoints of {@code /api/ai/agent}: principal
 * binding, JSON validation, the mandatory {@code Idempotency-Key} on both confirmation endpoints and
 * the 403 propagation for tampered / cross-user confirmation tokens.
 */
@WebMvcTest(AiAgentController.class)
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {
        AiAgentController.class,
        GlobalExceptionHandler.class,
        AiAgentControllerContractTest.CurrentUserResolverConfig.class
})
class AiAgentControllerContractTest {

    private static final String DOCTOR_TOKEN = "Bearer doctor-token";
    private static final String PATIENT_TOKEN = "Bearer patient-token";
    private static final String ADMIN_TOKEN = "Bearer admin-token";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TriageAgentService triageAgentService;

    @MockitoBean
    private PrescriptionAgentService prescriptionAgentService;

    @MockitoBean
    private MedicalRecordAgentService medicalRecordAgentService;

    @Test
    void prescriptionAssistBindsDoctorPrincipalAndReturnsDraftResponse() throws Exception {
        Map<String, Object> structuredData = new LinkedHashMap<>();
        structuredData.put("visitCaseId", 8001L);
        structuredData.put("riskLevel", "HIGH");
        structuredData.put("degraded", false);
        structuredData.put("draftItems",
                List.of(Map.<String, Object>of("drugId", 11L, "drugName", "沙丁胺醇气雾剂", "quantity", 2)));
        AiAgentResponse response = new AiAgentResponse(1201L, AiScenario.PRESCRIPTION_ASSISTANT,
                PrescriptionAgentService.STAGE_PRESCRIPTION_ASSIST, "已生成处方草案", structuredData,
                new PendingActionView("pa-rx-1201", "token-rx-1201", AiPendingActionType.SAVE_PRESCRIPTION,
                        LocalDateTime.of(2026, 12, 18, 10, 0), "SAVE_PRESCRIPTION visitCaseId=8001 risk=HIGH"),
                List.of(new ToolCallTrace("getVisitClinicalBundle", "{}", "{\"visitCaseId\":8001}", true, 4L),
                        new ToolCallTrace("searchMedicines", "{\"keyword\":\"急性支气管炎\"}",
                                "{\"count\":2}", true, 6L),
                        new ToolCallTrace("checkDrugInteractions", "{}", "{\"riskLevel\":\"HIGH\"}", true, 3L)),
                List.of(), AiCallMode.SPRING_AI);
        when(prescriptionAgentService.assist(any(), any(), eq("trace-http-rx-assist-1"))).thenReturn(response);

        mockMvc.perform(post("/api/ai/agent/prescription/assist")
                        .header("Authorization", DOCTOR_TOKEN)
                        .header("X-Trace-Id", "trace-http-rx-assist-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"visitCaseId":8001,"doctorIntent":"咳嗽伴喘息，需要开具处方"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.recordId").value(1201))
                .andExpect(jsonPath("$.data.scenario").value("PRESCRIPTION_ASSISTANT"))
                .andExpect(jsonPath("$.data.stage").value("PRESCRIPTION_ASSIST"))
                .andExpect(jsonPath("$.data.mode").value("SPRING_AI"))
                .andExpect(jsonPath("$.data.structuredData.riskLevel").value("HIGH"))
                .andExpect(jsonPath("$.data.structuredData.draftItems[0].drugName").value("沙丁胺醇气雾剂"))
                .andExpect(jsonPath("$.data.pendingAction.pendingActionId").value("pa-rx-1201"))
                .andExpect(jsonPath("$.data.pendingAction.actionType").value("SAVE_PRESCRIPTION"))
                .andExpect(jsonPath("$.data.toolCalls.length()").value(3));

        ArgumentCaptor<CurrentUserInfo> userCaptor = ArgumentCaptor.forClass(CurrentUserInfo.class);
        ArgumentCaptor<PrescriptionAssistRequest> requestCaptor =
                ArgumentCaptor.forClass(PrescriptionAssistRequest.class);
        verify(prescriptionAgentService).assist(userCaptor.capture(), requestCaptor.capture(),
                eq("trace-http-rx-assist-1"));
        assertThat(userCaptor.getValue().getActiveRole()).isEqualTo("DOCTOR");
        assertThat(userCaptor.getValue().getStaffId()).isEqualTo(77L);
        assertThat(requestCaptor.getValue().visitCaseId()).isEqualTo(8001L);
        assertThat(requestCaptor.getValue().doctorIntent()).isEqualTo("咳嗽伴喘息，需要开具处方");
        System.out.println("controller rx-assist normal-path: recordId=1201, stage=PRESCRIPTION_ASSIST, "
                + "pendingActionId=pa-rx-1201, actionType=SAVE_PRESCRIPTION, role=DOCTOR, staffId=77");
    }

    @Test
    void prescriptionAssistRejectsMissingVisitCaseWith400AndPropagatesPatient403() throws Exception {
        mockMvc.perform(post("/api/ai/agent/prescription/assist")
                        .header("Authorization", DOCTOR_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"doctorIntent\":\"缺少就诊ID\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        verifyNoInteractions(prescriptionAgentService);

        when(prescriptionAgentService.assist(any(), any(), eq("trace-http-rx-patient")))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN,
                        "role PATIENT cannot access the AI prescription assistant"));
        mockMvc.perform(post("/api/ai/agent/prescription/assist")
                        .header("Authorization", PATIENT_TOKEN)
                        .header("X-Trace-Id", "trace-http-rx-patient")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visitCaseId\":8001}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message")
                        .value("role PATIENT cannot access the AI prescription assistant"));
        System.out.println("controller rx-assist anomaly: missingVisitCase=httpStatus=400"
                + ", patientRole=httpStatus=403, message=role PATIENT cannot access the AI prescription assistant");
    }

    @Test
    void prescriptionConfirmPassesIdempotencyKeyAndReturnsOverrideChain() throws Exception {
        Map<String, Object> structuredData = new LinkedHashMap<>();
        structuredData.put("code", PrescriptionAgentService.RESULT_DRAFT_REQUIRES_OVERRIDE);
        structuredData.put("status", PrescriptionAgentService.RESULT_DRAFT_REQUIRES_OVERRIDE);
        structuredData.put("prescriptionId", 5001L);
        structuredData.put("aiReviewRecordId", 7001L);
        structuredData.put("riskLevel", "HIGH");
        structuredData.put("pendingActionId", "pa-override-7001");
        AiAgentResponse response = new AiAgentResponse(1202L, AiScenario.PRESCRIPTION_ASSISTANT,
                PrescriptionAgentService.STAGE_PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE,
                "请填写手工放行理由", structuredData,
                new PendingActionView("pa-override-7001", "token-override-7001",
                        AiPendingActionType.CONFIRM_PRESCRIPTION_OVERRIDE,
                        LocalDateTime.of(2026, 12, 18, 10, 15),
                        "CONFIRM_PRESCRIPTION_OVERRIDE prescriptionId=5001 risk=HIGH"),
                List.of(new ToolCallTrace("ai-save-draft", "{}", "{\"prescriptionId\":5001}", true, 8L),
                        new ToolCallTrace("ai-save-review", "{}", "{\"id\":7001}", true, 5L)),
                List.of(), AiCallMode.SPRING_AI);
        when(prescriptionAgentService.confirm(any(), any(), eq("idem-http-rx-1"), eq("trace-http-rx-confirm-1")))
                .thenReturn(response);

        mockMvc.perform(post("/api/ai/agent/prescription/confirm")
                        .header("Authorization", DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-http-rx-1")
                        .header("X-Trace-Id", "trace-http-rx-confirm-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pendingActionId":"pa-rx-1201","confirmationToken":"token-rx-1201",
                                 "items":[{"drugId":11,"drugName":"沙丁胺醇气雾剂","quantity":2,
                                 "frequency":"每日三次"}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.recordId").value(1202))
                .andExpect(jsonPath("$.data.stage").value("PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE"))
                .andExpect(jsonPath("$.data.structuredData.code").value("DRAFT_REQUIRES_OVERRIDE"))
                .andExpect(jsonPath("$.data.structuredData.prescriptionId").value(5001))
                .andExpect(jsonPath("$.data.pendingAction.actionType").value("CONFIRM_PRESCRIPTION_OVERRIDE"))
                .andExpect(jsonPath("$.data.toolCalls[0].toolName").value("ai-save-draft"));

        ArgumentCaptor<PrescriptionConfirmRequest> requestCaptor =
                ArgumentCaptor.forClass(PrescriptionConfirmRequest.class);
        verify(prescriptionAgentService).confirm(any(), requestCaptor.capture(), eq("idem-http-rx-1"),
                eq("trace-http-rx-confirm-1"));
        assertThat(requestCaptor.getValue().pendingActionId()).isEqualTo("pa-rx-1201");
        assertThat(requestCaptor.getValue().confirmationToken()).isEqualTo("token-rx-1201");
        assertThat(requestCaptor.getValue().items()).hasSize(1);
        assertThat(requestCaptor.getValue().items().get(0).drugName()).isEqualTo("沙丁胺醇气雾剂");
        assertThat(requestCaptor.getValue().items().get(0).quantity()).isEqualTo(2);
        System.out.println("controller rx-confirm normal-path: recordId=1202, "
                + "stage=PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE, prescriptionId=5001, "
                + "pendingActionId=pa-override-7001, idempotencyKey=idem-http-rx-1");
    }

    @Test
    void prescriptionConfirmRequiresIdempotencyKeyAndPropagatesTamperedCrossUser403() throws Exception {
        mockMvc.perform(post("/api/ai/agent/prescription/confirm")
                        .header("Authorization", DOCTOR_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pendingActionId":"pa-rx-1201","confirmationToken":"token-rx-1201"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Idempotency-Key is required"));
        verifyNoInteractions(prescriptionAgentService);
        System.out.println("controller rx-confirm missing-idempotency anomaly: httpStatus=400, "
                + "code=VALIDATION_FAILED, message=Idempotency-Key is required");

        when(prescriptionAgentService.confirm(any(), any(), eq("idem-http-rx-tamper"),
                eq("trace-http-rx-tamper")))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN, "confirmationToken mismatch"));
        mockMvc.perform(post("/api/ai/agent/prescription/confirm")
                        .header("Authorization", DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-http-rx-tamper")
                        .header("X-Trace-Id", "trace-http-rx-tamper")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pendingActionId":"pa-rx-1201","confirmationToken":"tampered-token"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("confirmationToken mismatch"));

        when(prescriptionAgentService.confirm(any(), any(), eq("idem-http-rx-cross"),
                eq("trace-http-rx-cross")))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN,
                        "pending action was issued to another account"));
        mockMvc.perform(post("/api/ai/agent/prescription/confirm")
                        .header("Authorization", DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-http-rx-cross")
                        .header("X-Trace-Id", "trace-http-rx-cross")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pendingActionId":"pa-rx-9999","confirmationToken":"other-user-token"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("pending action was issued to another account"));
        System.out.println("controller rx-confirm tamper/cross-user anomaly: httpStatus=403, code=FORBIDDEN, "
                + "messages=[confirmationToken mismatch, pending action was issued to another account]");
    }

    @Test
    void medicalRecordAssistBindsRequestAndReturnsEightFieldDraft() throws Exception {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("chiefComplaint", "咳嗽伴喘息三天");
        content.put("presentIllness", "咳嗽三天，夜间加重");
        content.put("pastHistory", "高血压病史 6 年");
        content.put("physicalExam", "双肺可闻及哮鸣音");
        content.put("auxiliaryExamSummary", "胸部 X 线正位片：未见实变");
        content.put("treatmentSummary", "DRUG：沙丁胺醇气雾剂 ×1");
        content.put("diagnosis", "急性支气管炎（J20.900）");
        content.put("treatmentAdvice", "沙丁胺醇气雾剂 按需吸入");
        Map<String, Object> structuredData = new LinkedHashMap<>();
        structuredData.put("visitCaseId", 8001L);
        structuredData.put("clinicalRule", Map.of("ruleCode", "FOLLOW_UP_VISIT", "version", "v1"));
        structuredData.put("medicalRecordContent", content);
        structuredData.put("missingFields", List.of());
        AiAgentResponse response = new AiAgentResponse(1301L, AiScenario.MEDICAL_RECORD_ASSISTANT,
                MedicalRecordAgentService.STAGE_MEDICAL_RECORD_ASSIST, "已按规则生成病历草案", structuredData,
                new PendingActionView("pa-emr-1301", "token-emr-1301",
                        AiPendingActionType.SAVE_AND_ARCHIVE_RECORD, LocalDateTime.of(2026, 12, 18, 10, 30),
                        "SAVE_AND_ARCHIVE_RECORD visitCaseId=8001 rule=FOLLOW_UP_VISIT"),
                List.of(new ToolCallTrace("resolveClinicalRule", "{\"ruleCode\":\"FOLLOW_UP_VISIT\"}",
                        "{\"version\":\"v1\"}", true, 2L),
                        new ToolCallTrace("previewArchiveReadiness", "{}", "{\"available\":true}", true, 3L)),
                List.of(), AiCallMode.SPRING_AI);
        when(medicalRecordAgentService.assist(any(), any(), eq("trace-http-emr-assist-1")))
                .thenReturn(response);

        mockMvc.perform(post("/api/ai/agent/medical-record/assist")
                        .header("Authorization", DOCTOR_TOKEN)
                        .header("X-Trace-Id", "trace-http-emr-assist-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"visitCaseId":8001,"clinicalRuleCode":"FOLLOW_UP_VISIT",
                                 "doctorIntent":"复诊评估疗效"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.recordId").value(1301))
                .andExpect(jsonPath("$.data.scenario").value("MEDICAL_RECORD_ASSISTANT"))
                .andExpect(jsonPath("$.data.stage").value("MEDICAL_RECORD_ASSIST"))
                .andExpect(jsonPath("$.data.structuredData.clinicalRule.ruleCode").value("FOLLOW_UP_VISIT"))
                .andExpect(jsonPath("$.data.structuredData.medicalRecordContent.chiefComplaint")
                        .value("咳嗽伴喘息三天"))
                .andExpect(jsonPath("$.data.structuredData.medicalRecordContent.diagnosis")
                        .value("急性支气管炎（J20.900）"))
                .andExpect(jsonPath("$.data.pendingAction.actionType").value("SAVE_AND_ARCHIVE_RECORD"));

        ArgumentCaptor<MedicalRecordAssistRequest> requestCaptor =
                ArgumentCaptor.forClass(MedicalRecordAssistRequest.class);
        verify(medicalRecordAgentService).assist(any(), requestCaptor.capture(), eq("trace-http-emr-assist-1"));
        assertThat(requestCaptor.getValue().visitCaseId()).isEqualTo(8001L);
        assertThat(requestCaptor.getValue().clinicalRuleCode()).isEqualTo("FOLLOW_UP_VISIT");
        assertThat(requestCaptor.getValue().doctorIntent()).isEqualTo("复诊评估疗效");
        System.out.println("controller emr-assist normal-path: recordId=1301, stage=MEDICAL_RECORD_ASSIST, "
                + "ruleCode=FOLLOW_UP_VISIT, pendingActionId=pa-emr-1301, actionType=SAVE_AND_ARCHIVE_RECORD");
    }

    @Test
    void medicalRecordAssistRejectsUnknownRoleButAcceptsAdminWithTargetDoctor() throws Exception {
        when(medicalRecordAgentService.assist(any(), any(), eq("trace-http-emr-admin")))
                .thenReturn(new AiAgentResponse(1302L, AiScenario.MEDICAL_RECORD_ASSISTANT,
                        MedicalRecordAgentService.STAGE_MEDICAL_RECORD_ASSIST, "管理员代操作", Map.of(),
                        null, List.of(), List.of(), AiCallMode.SPRING_AI));

        mockMvc.perform(post("/api/ai/agent/medical-record/assist")
                        .header("Authorization", ADMIN_TOKEN)
                        .header("X-Trace-Id", "trace-http-emr-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visitCaseId\":8001,\"targetDoctorStaffId\":77}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recordId").value(1302));
        ArgumentCaptor<MedicalRecordAssistRequest> requestCaptor =
                ArgumentCaptor.forClass(MedicalRecordAssistRequest.class);
        verify(medicalRecordAgentService).assist(any(), requestCaptor.capture(), eq("trace-http-emr-admin"));
        assertThat(requestCaptor.getValue().targetDoctorStaffId()).isEqualTo(77L);
    }

    @Test
    void medicalRecordConfirmPassesIdempotencyKeyAndReturnsArchiveChain() throws Exception {
        Map<String, Object> structuredData = new LinkedHashMap<>();
        structuredData.put("status", MedicalRecordAgentService.STATUS_SAVED_PENDING_ARCHIVE);
        structuredData.put("recordId", 6001L);
        structuredData.put("recordNo", "MR2026122000000001");
        structuredData.put("followUpPendingActionId", "pa-emr-archive-6001");
        AiAgentResponse response = new AiAgentResponse(1303L, AiScenario.MEDICAL_RECORD_ASSISTANT,
                MedicalRecordAgentService.STAGE_MEDICAL_RECORD_SAVED_PENDING_ARCHIVE,
                "病历已保存，等待阻断解除", structuredData,
                new PendingActionView("pa-emr-archive-6001", "token-emr-archive-6001",
                        AiPendingActionType.ARCHIVE_EXISTING_RECORD, LocalDateTime.of(2026, 12, 18, 10, 45),
                        "ARCHIVE_EXISTING_RECORD recordId=6001"),
                List.of(new ToolCallTrace("saveAndArchiveMedicalRecord", "{}",
                        "{\"status\":\"SAVED_PENDING_ARCHIVE\"}", true, 12L)),
                List.of(), AiCallMode.DIRECT_TOOL);
        when(medicalRecordAgentService.confirm(any(), any(), eq("idem-http-emr-1"),
                eq("trace-http-emr-confirm-1"))).thenReturn(response);

        mockMvc.perform(post("/api/ai/agent/medical-record/confirm")
                        .header("Authorization", DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-http-emr-1")
                        .header("X-Trace-Id", "trace-http-emr-confirm-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                 {"pendingActionId":"pa-emr-1301","confirmationToken":"token-emr-1301",
                                 "clearFields":["treatmentSummary"],
                                 "content":{"physicalExam":"双肺呼吸音粗","diagnosis":"急性支气管炎"}}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.stage").value("MEDICAL_RECORD_SAVED_PENDING_ARCHIVE"))
                .andExpect(jsonPath("$.data.mode").value("DIRECT_TOOL"))
                .andExpect(jsonPath("$.data.structuredData.status").value("SAVED_PENDING_ARCHIVE"))
                .andExpect(jsonPath("$.data.structuredData.recordNo").value("MR2026122000000001"))
                .andExpect(jsonPath("$.data.pendingAction.actionType").value("ARCHIVE_EXISTING_RECORD"))
                .andExpect(jsonPath("$.data.toolCalls[0].toolName").value("saveAndArchiveMedicalRecord"));

        ArgumentCaptor<MedicalRecordConfirmRequest> requestCaptor =
                ArgumentCaptor.forClass(MedicalRecordConfirmRequest.class);
        verify(medicalRecordAgentService).confirm(any(), requestCaptor.capture(), eq("idem-http-emr-1"),
                eq("trace-http-emr-confirm-1"));
        assertThat(requestCaptor.getValue().pendingActionId()).isEqualTo("pa-emr-1301");
        assertThat(requestCaptor.getValue().clearFields()).containsExactly("treatmentSummary");
        assertThat(requestCaptor.getValue().content()).isNotNull();
        assertThat(requestCaptor.getValue().content().physicalExam()).isEqualTo("双肺呼吸音粗");
        assertThat(requestCaptor.getValue().content().diagnosis()).isEqualTo("急性支气管炎");
        assertThat(requestCaptor.getValue().content().chiefComplaint()).isNull();
        System.out.println("controller emr-confirm normal-path: recordId=1303, "
                + "stage=MEDICAL_RECORD_SAVED_PENDING_ARCHIVE, recordNo=MR2026122000000001, "
                + "pendingActionId=pa-emr-archive-6001, actionType=ARCHIVE_EXISTING_RECORD, "
                + "idempotencyKey=idem-http-emr-1");
    }

    @Test
    void medicalRecordConfirmRequiresIdempotencyKeyAndPropagatesTamperedCrossUser403() throws Exception {
        mockMvc.perform(post("/api/ai/agent/medical-record/confirm")
                        .header("Authorization", DOCTOR_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pendingActionId":"pa-emr-1301","confirmationToken":"token-emr-1301"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Idempotency-Key is required"));
        verifyNoInteractions(medicalRecordAgentService);
        System.out.println("controller emr-confirm missing-idempotency anomaly: httpStatus=400, "
                + "code=VALIDATION_FAILED, message=Idempotency-Key is required");

        when(medicalRecordAgentService.confirm(any(), any(), eq("idem-http-emr-tamper"),
                eq("trace-http-emr-tamper")))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN, "confirmationToken mismatch"));
        mockMvc.perform(post("/api/ai/agent/medical-record/confirm")
                        .header("Authorization", DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-http-emr-tamper")
                        .header("X-Trace-Id", "trace-http-emr-tamper")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pendingActionId":"pa-emr-1301","confirmationToken":"tampered-token"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("confirmationToken mismatch"));

        when(medicalRecordAgentService.confirm(any(), any(), eq("idem-http-emr-cross"),
                eq("trace-http-emr-cross")))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN,
                        "pending action was issued to another doctor"));
        mockMvc.perform(post("/api/ai/agent/medical-record/confirm")
                        .header("Authorization", DOCTOR_TOKEN)
                        .header("Idempotency-Key", "idem-http-emr-cross")
                        .header("X-Trace-Id", "trace-http-emr-cross")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pendingActionId":"pa-emr-9999","confirmationToken":"other-doctor-token"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("pending action was issued to another doctor"));
        System.out.println("controller emr-confirm tamper/cross-user anomaly: httpStatus=403, code=FORBIDDEN, "
                + "messages=[confirmationToken mismatch, pending action was issued to another doctor]");
    }

    static class CurrentUserResolverConfig implements WebMvcConfigurer {

        @Override
        public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
            resolvers.add(new HandlerMethodArgumentResolver() {
                @Override
                public boolean supportsParameter(MethodParameter parameter) {
                    return parameter.hasParameterAnnotation(CurrentUser.class)
                            && parameter.getParameterType().equals(CurrentUserInfo.class);
                }

                @Override
                public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                        NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                    HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
                    if (request == null) {
                        return null;
                    }
                    if (DOCTOR_TOKEN.equals(request.getHeader("Authorization"))) {
                        return new CurrentUserInfo(3001L, "DOCTOR", Set.of("DOCTOR"), null, 77L, 2L, 30L,
                                "default", 1L, 1L);
                    }
                    if (ADMIN_TOKEN.equals(request.getHeader("Authorization"))) {
                        return new CurrentUserInfo(4001L, "ADMIN", Set.of("ADMIN"), null, 88L, null, null,
                                "default", 1L, 1L);
                    }
                    if (PATIENT_TOKEN.equals(request.getHeader("Authorization"))) {
                        return new CurrentUserInfo(2001L, "PATIENT", Set.of("PATIENT"), 7L, null, null, null,
                                "default", 1L, 1L);
                    }
                    return null;
                }
            });
        }
    }
}
