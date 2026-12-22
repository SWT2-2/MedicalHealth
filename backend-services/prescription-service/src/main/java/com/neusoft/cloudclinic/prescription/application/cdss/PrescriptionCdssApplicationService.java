package com.neusoft.cloudclinic.prescription.application.cdss;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.prescription.domain.Prescription;
import com.neusoft.cloudclinic.prescription.domain.PrescriptionItem;
import com.neusoft.cloudclinic.prescription.dto.CdssDrugItemRequest;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionCdssPreviewRequest;
import com.neusoft.cloudclinic.prescription.dto.PrescriptionCdssResponse;
import com.neusoft.cloudclinic.prescription.dto.VisitCaseSnapshot;
import com.neusoft.cloudclinic.prescription.infrastructure.catalog.CatalogServiceClient;
import com.neusoft.cloudclinic.prescription.infrastructure.outpatient.OutpatientServiceClient;
import com.neusoft.cloudclinic.prescription.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionItemRepository;
import com.neusoft.cloudclinic.prescription.repository.PrescriptionRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dedicated application service for T4-2 deterministic CDSS and 24h chronopharmacology.
 *
 * <p>Kept deliberately separate from {@code PrescriptionApplicationService} so existing constructor
 * signatures and {@code requirePrescriptionReadAccess} remain untouched.</p>
 */
@Service
public class PrescriptionCdssApplicationService {

    private static final Logger log = LoggerFactory.getLogger(PrescriptionCdssApplicationService.class);

    private final PrescriptionRepository prescriptionRepository;
    private final PrescriptionItemRepository itemRepository;
    private final OutpatientServiceClient outpatientServiceClient;
    private final CatalogServiceClient catalogServiceClient;
    private final PatientServiceClient patientServiceClient;
    private final PrescriptionCdssEngine engine;

    public PrescriptionCdssApplicationService(
            PrescriptionRepository prescriptionRepository,
            PrescriptionItemRepository itemRepository,
            OutpatientServiceClient outpatientServiceClient,
            CatalogServiceClient catalogServiceClient,
            PatientServiceClient patientServiceClient,
            PrescriptionCdssEngine engine) {
        this.prescriptionRepository = prescriptionRepository;
        this.itemRepository = itemRepository;
        this.outpatientServiceClient = outpatientServiceClient;
        this.catalogServiceClient = catalogServiceClient;
        this.patientServiceClient = patientServiceClient;
        this.engine = engine;
    }

    @Transactional(readOnly = true)
    public PrescriptionCdssResponse preview(CurrentUserInfo currentUser, PrescriptionCdssPreviewRequest request) {
        requirePreviewAccess(currentUser);
        String traceId = UUID.randomUUID().toString();
        Long patientId = null;
        LocalDate referenceDate = LocalDate.now();
        boolean patientLookupAvailable = false;
        PatientServiceClient.PatientSummary summary = null;

        if (request.visitCaseId() != null) {
            VisitCaseSnapshot visitCase = outpatientServiceClient.getVisitCase(request.visitCaseId());
            if (visitCase == null || visitCase.id() == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "visit case not found");
            }
            if (!"ADMIN".equals(currentUser.getActiveRole())
                    && !Objects.equals(visitCase.doctorStaffId(), currentUser.getStaffId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "doctor can only preview CDSS for own visit cases");
            }
            patientId = visitCase.patientId();
            if (visitCase.appointmentDate() != null) {
                referenceDate = visitCase.appointmentDate();
            }
            if (patientId != null) {
                summary = patientServiceClient.getPatientSummary(patientId,
                        toActorEnvelope(currentUser, patientId, visitCase.doctorStaffId()), traceId);
                patientLookupAvailable = summary != null;
            }
        }

        List<PrescriptionCdssEngine.CdssDrugItem> engineItems = new ArrayList<>();
        int index = 1;
        for (CdssDrugItemRequest item : request.items()) {
            String resolvedName = resolveDrugName(item.drugId(), item.drugName(), traceId, index);
            engineItems.add(new PrescriptionCdssEngine.CdssDrugItem(
                    index++,
                    item.drugId(),
                    resolvedName,
                    item.dosage(),
                    item.usageMethod(),
                    item.frequency(),
                    item.durationDays(),
                    item.quantity()));
        }

        PrescriptionCdssEngine.CdssEvaluationContext ctx = new PrescriptionCdssEngine.CdssEvaluationContext(
                null,
                request.diagnosisSummary(),
                engineItems,
                summary == null ? null : summary.gender(),
                summary == null ? null : summary.birthDate(),
                summary == null ? null : summary.allergyHistory(),
                referenceDate,
                patientLookupAvailable);
        PrescriptionCdssResponse response = engine.evaluate(ctx);
        log.info("CDSS preview evaluated: actorRole={} actorId={} visitCaseId={} risk={} unassessableItems={}",
                currentUser.getActiveRole(), actorId(currentUser), request.visitCaseId(),
                response.overallRiskLevel(), response.coverage().unassessableItems());
        return response;
    }

    @Transactional(readOnly = true)
    public Object getPrescriptionCdss(CurrentUserInfo currentUser, Long prescriptionId) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        Prescription prescription = prescriptionRepository.findById(prescriptionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "prescription not found"));
        requireCdssReadAccess(currentUser, prescription);

        String traceId = UUID.randomUUID().toString();
        List<PrescriptionItem> savedItems = itemRepository.findByPrescriptionIdOrderByIdAsc(prescriptionId);
        List<PrescriptionCdssEngine.CdssDrugItem> engineItems = new ArrayList<>();
        int index = 1;
        for (PrescriptionItem item : savedItems) {
            engineItems.add(new PrescriptionCdssEngine.CdssDrugItem(
                    index++,
                    item.getDrugId(),
                    item.getDrugName(),
                    item.getDosage(),
                    item.getUsageMethod(),
                    item.getFrequency(),
                    item.getDurationDays(),
                    item.getQuantity()));
        }

        // Anchor age strictly to prescription creation date (or visitCase.appointmentDate) so historical
        // prescriptions never drift when viewed years later.
        LocalDate referenceDate = prescription.getCreatedAt() != null
                ? prescription.getCreatedAt().toLocalDate()
                : resolveVisitDate(prescription.getVisitCaseId());

        PatientServiceClient.PatientSummary summary = patientServiceClient.getPatientSummary(
                prescription.getPatientId(),
                toActorEnvelope(currentUser, prescription.getPatientId(), prescription.getDoctorStaffId()),
                traceId);
        boolean patientLookupAvailable = summary != null;

        PrescriptionCdssEngine.CdssEvaluationContext ctx = new PrescriptionCdssEngine.CdssEvaluationContext(
                prescription.getId(),
                prescription.getDiagnosisSummary(),
                engineItems,
                summary == null ? null : summary.gender(),
                summary == null ? null : summary.birthDate(),
                summary == null ? null : summary.allergyHistory(),
                referenceDate,
                patientLookupAvailable);
        PrescriptionCdssResponse full = engine.evaluate(ctx);

        log.info("CDSS detail evaluated: actorRole={} actorId={} prescriptionId={} risk={} unassessableItems={}",
                currentUser.getActiveRole(), actorId(currentUser), prescriptionId,
                full.overallRiskLevel(), full.coverage().unassessableItems());

        if ("PATIENT".equals(currentUser.getActiveRole())) {
            return full.toPatientTimeline();
        }
        return full;
    }

    private void requirePreviewAccess(CurrentUserInfo currentUser) {
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.AUTH_REQUIRED);
        }
        String role = currentUser.getActiveRole();
        if ("ADMIN".equals(role)) {
            return;
        }
        if ("DOCTOR".equals(role) && currentUser.getStaffId() != null) {
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "only doctors or admins can preview prescription CDSS");
    }

    private void requireCdssReadAccess(CurrentUserInfo currentUser, Prescription prescription) {
        String role = currentUser.getActiveRole();
        if ("ADMIN".equals(role) || "PHARMACY".equals(role)) {
            return;
        }
        if ("DOCTOR".equals(role) && currentUser.getStaffId() != null
                && currentUser.getStaffId().equals(prescription.getDoctorStaffId())) {
            return;
        }
        if ("PATIENT".equals(role) && currentUser.getPatientId() != null
                && currentUser.getPatientId().equals(prescription.getPatientId())) {
            return;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN, "current role cannot read prescription CDSS");
    }

    private String resolveDrugName(Long drugId, String drugName, String traceId, int lineNo) {
        if (drugId != null && (drugName == null || drugName.isBlank()) && catalogServiceClient != null) {
            try {
                CatalogServiceClient.MedicineSnapshot snapshot = catalogServiceClient.resolveMedicine(drugId, null, traceId);
                if (snapshot != null && snapshot.genericName() != null && !snapshot.genericName().isBlank()) {
                    return snapshot.genericName();
                }
            } catch (RuntimeException e) {
                log.debug("catalog lookup skipped on CDSS preview line {}: {}", lineNo, e.getClass().getSimpleName());
            }
        }
        return drugName;
    }

    private LocalDate resolveVisitDate(Long visitCaseId) {
        if (visitCaseId == null || outpatientServiceClient == null) {
            return null;
        }
        try {
            VisitCaseSnapshot snapshot = outpatientServiceClient.getVisitCase(visitCaseId);
            return snapshot == null ? null : snapshot.appointmentDate();
        } catch (RuntimeException e) {
            log.debug("visit case date lookup failed for visitCaseId={}: {}", visitCaseId, e.getClass().getSimpleName());
            return null;
        }
    }

    private InternalActorEnvelope toActorEnvelope(CurrentUserInfo currentUser, Long targetPatientId,
            Long targetDoctorStaffId) {
        return new InternalActorEnvelope(
                currentUser.getAccountId(),
                currentUser.getActiveRole(),
                currentUser.getStaffId(),
                currentUser.getPatientId(),
                targetPatientId,
                targetDoctorStaffId,
                null);
    }

    private Long actorId(CurrentUserInfo currentUser) {
        if (currentUser.getStaffId() != null) {
            return currentUser.getStaffId();
        }
        if (currentUser.getPatientId() != null) {
            return currentUser.getPatientId();
        }
        return currentUser.getAccountId();
    }
}
