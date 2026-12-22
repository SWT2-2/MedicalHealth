package com.neusoft.cloudclinic.prescription.application.cdss;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.prescription.domain.Prescription;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionItem;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionStatus;
import com.neusoft.cloudclinic.prescription.dto.CdssDrugItemRequest;
import com.neusoft.cloudclinic.prescription.dto.PatientCdssTimelineResponse;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionCdssPreviewRequest;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionCdssResponse;
import com.neusoft.cloudclinic.prescription.dto.VisitCaseSnapshot;
import com.neusoft.cloudclinic.prescription.infrastructure.catalog.CatalogServiceClient;
import com.neusoft.cloudclinic.prescription.infrastructure.outpatient.OutpatientServiceClient;
import com.neusoft.cloudclinic.prescription.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionItemRepository;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class PrescriptionCdssAccessTest {

    private PrescriptionRepository prescriptionRepository;
    private PrescriptionItemRepository itemRepository;
    private OutpatientServiceClient outpatientServiceClient;
    private CatalogServiceClient catalogServiceClient;
    private PatientServiceClient patientServiceClient;
    private PrescriptionCdssApplicationService service;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        prescriptionRepository = mock(PrescriptionRepository.class);
        itemRepository = mock(PrescriptionItemRepository.class);
        outpatientServiceClient = mock(OutpatientServiceClient.class);
        catalogServiceClient = mock(CatalogServiceClient.class);
        patientServiceClient = mock(PatientServiceClient.class);
        PrescriptionCdssEngine engine = new PrescriptionCdssEngine(
                new PrescriptionCdssCatalog(), new ChronopharmacologyScheduleService());
        service = new PrescriptionCdssApplicationService(
                prescriptionRepository, itemRepository, outpatientServiceClient,
                catalogServiceClient, patientServiceClient, engine);
    }

    @Test
    void previewAllowsDoctorAndAdminAndRejectsPatientAndPharmacy() {
        var req = new PrescriptionCdssPreviewRequest(
                100L, "呼吸道感染",
                List.of(new CdssDrugItemRequest(1009L, "氯雷他定片", "10mg", "口服", "qd", null, 7, 1)));
        when(outpatientServiceClient.getVisitCase(100L)).thenReturn(new VisitCaseSnapshot(
                100L, "VC-100", 1L, 501L, "张三", 10L, "呼吸科", 20L, 200L, "张医生",
                LocalDate.of(2026, 12, 22), null, "IN_PROGRESS", 1L));
        when(patientServiceClient.getPatientSummary(eq(501L), any(), any()))
                .thenReturn(new PatientServiceClient.PatientSummary(
                        501L, "张三", "MALE", LocalDate.of(1990, 1, 1), "无药物过敏史", null));

        // Own doctor passes
        PrescriptionCdssResponse docRes = service.preview(user("DOCTOR", 200L, null), req);
        assertEquals(PrescriptionCdssResponse.RISK_SAFE, docRes.overallRiskLevel());

        // Another doctor forbidden
        BusinessException otherDocEx = assertThrows(BusinessException.class,
                () -> service.preview(user("DOCTOR", 999L, null), req));
        assertEquals(ErrorCode.FORBIDDEN, otherDocEx.getErrorCode());

        // Admin passes
        PrescriptionCdssResponse adminRes = service.preview(user("ADMIN", 1L, null), req);
        assertEquals(PrescriptionCdssResponse.RISK_SAFE, adminRes.overallRiskLevel());

        // Patient & Pharmacy forbidden on preview
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(BusinessException.class,
                () -> service.preview(user("PATIENT", null, 501L), req)).getErrorCode());
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(BusinessException.class,
                () -> service.preview(user("PHARMACY", 300L, null), req)).getErrorCode());
    }

    @Test
    void detailReturnsPhysicalPatientProjectionWithZeroClinicianLeakage() throws Exception {
        Prescription rx = new Prescription();
        ReflectionTestUtils.setField(rx, "id", 88L);
        ReflectionTestUtils.setField(rx, "createdAt", LocalDateTime.of(2026, 12, 22, 9, 0));
        rx.setPrescriptionNo("RX-88");
        rx.setStatus(PrescriptionStatus.CONFIRMED);
        rx.setVisitCaseId(100L);
        rx.setPatientId(501L);
        rx.setDoctorStaffId(200L);
        rx.setDiagnosisSummary("内部敏感诊断：疑似恶性病变");

        PrescriptionItem item1 = buildItem(88L, 1013L, "头孢呋辛酯片", "0.25g", "餐后口服", "bid", 5);
        PrescriptionItem item2 = buildItem(88L, 1026L, "双歧杆菌三联活菌胶囊", "2粒", "餐后口服", "bid", 5);

        when(prescriptionRepository.findById(88L)).thenReturn(Optional.of(rx));
        when(itemRepository.findByPrescriptionIdOrderByIdAsc(88L)).thenReturn(List.of(item1, item2));
        when(patientServiceClient.getPatientSummary(eq(501L), any(), any()))
                .thenReturn(new PatientServiceClient.PatientSummary(
                        501L, "张三", "MALE", LocalDate.of(1990, 1, 1), "青霉素过敏史", null));

        // 1. Own patient receives physical PatientCdssTimelineResponse with zero clinician fields
        Object patientObj = service.getPrescriptionCdss(user("PATIENT", null, 501L), 88L);
        PatientCdssTimelineResponse patientView = assertInstanceOf(PatientCdssTimelineResponse.class, patientObj);
        String patientJson = objectMapper.writeValueAsString(patientView);
        assertFalse(patientJson.contains("radarScores"), "must never leak radarScores");
        assertFalse(patientJson.contains("safetyGraph"), "must never leak safetyGraph");
        assertFalse(patientJson.contains("ddiFindings"), "must never leak ddiFindings");
        assertFalse(patientJson.contains("tcmCompatibilityFindings"), "must never leak tcmCompatibilityFindings");
        assertFalse(patientJson.contains("populationFindings"), "must never leak populationFindings");
        assertFalse(patientJson.contains("内部敏感诊断"), "must never leak diagnosis");
        assertTrue(patientJson.contains("timelineSlots"));

        // 2. Other patient forbidden
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(BusinessException.class,
                () -> service.getPrescriptionCdss(user("PATIENT", null, 999L), 88L)).getErrorCode());

        // 3. PHARMACY & ADMIN & own DOCTOR receive full PrescriptionCdssResponse
        assertInstanceOf(PrescriptionCdssResponse.class,
                service.getPrescriptionCdss(user("PHARMACY", 300L, null), 88L));
        assertInstanceOf(PrescriptionCdssResponse.class,
                service.getPrescriptionCdss(user("ADMIN", 1L, null), 88L));
        assertInstanceOf(PrescriptionCdssResponse.class,
                service.getPrescriptionCdss(user("DOCTOR", 200L, null), 88L));

        // 4. Other doctor forbidden
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(BusinessException.class,
                () -> service.getPrescriptionCdss(user("DOCTOR", 201L, null), 88L)).getErrorCode());

        // 5. Missing prescription -> NOT_FOUND
        when(prescriptionRepository.findById(9999L)).thenReturn(Optional.empty());
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(BusinessException.class,
                () -> service.getPrescriptionCdss(user("ADMIN", 1L, null), 9999L)).getErrorCode());
    }

    private CurrentUserInfo user(String role, Long staffId, Long patientId) {
        return new CurrentUserInfo(1L, role, Set.of(role), patientId, staffId, 10L, null, "default", 1L, 1L);
    }

    private PrescriptionItem buildItem(Long rxId, Long drugId, String name, String dosage, String usage, String freq, int days) {
        PrescriptionItem item = new PrescriptionItem();
        item.setPrescriptionId(rxId);
        item.setDrugId(drugId);
        item.setDrugName(name);
        item.setDosage(dosage);
        item.setUsageMethod(usage);
        item.setFrequency(freq);
        item.setDurationDays(days);
        item.setQuantity(1);
        item.setUnitPrice(BigDecimal.TEN);
        item.setAmount(BigDecimal.TEN);
        return item;
    }
}
