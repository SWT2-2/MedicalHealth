package com.neusoft.cloudclinic.catalog.application;

import com.neusoft.cloudclinic.catalog.domain.Department;
import com.neusoft.cloudclinic.catalog.domain.DoctorProfile;
import com.neusoft.cloudclinic.catalog.domain.DoctorSchedule;
import com.neusoft.cloudclinic.catalog.domain.MedicalItem;
import com.neusoft.cloudclinic.catalog.domain.MedicineCatalog;
import com.neusoft.cloudclinic.catalog.domain.PrescriptionTemplate;
import com.neusoft.cloudclinic.catalog.domain.PrescriptionTemplateItem;
import com.neusoft.cloudclinic.catalog.domain.StaffProfile;
import com.neusoft.cloudclinic.catalog.dto.DepartmentResponse;
import com.neusoft.cloudclinic.catalog.dto.DoctorDetailResponse;
import com.neusoft.cloudclinic.catalog.dto.DoctorSummaryResponse;
import com.neusoft.cloudclinic.catalog.dto.MedicalItemResponse;
import com.neusoft.cloudclinic.catalog.dto.MedicineResponse;
import com.neusoft.cloudclinic.catalog.dto.PrescriptionTemplateDetailResponse;
import com.neusoft.cloudclinic.catalog.dto.PrescriptionTemplateItemResponse;
import com.neusoft.cloudclinic.catalog.dto.PrescriptionTemplateSummaryResponse;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSnapshotResponse;
import com.neusoft.cloudclinic.catalog.dto.StaffResponse;

import java.util.List;

final class CatalogMappingSupport {

    private CatalogMappingSupport() {
    }

    static DepartmentResponse toDepartmentResponse(Department department) {
        return new DepartmentResponse(department.getId(), department.getCode(), department.getName(),
                department.getDepartmentType(), department.getLocation(), department.getTriageEnabled(),
                department.getTriageKeywords(), department.getDescription(), department.getSortOrder(),
                department.getStatus(), department.getVersion());
    }

    static StaffResponse toStaffResponse(StaffProfile staff) {
        return toStaffResponse(staff, null);
    }

    static StaffResponse toStaffResponse(StaffProfile staff, Long doctorProfileId) {
        return new StaffResponse(staff.getId(), staff.getStaffNo(), staff.getName(), staff.getStaffRole(),
                staff.getDepartmentId(), staff.getDepartmentName(), staff.getTitle(), staff.getPhone(),
                staff.getStatus(), staff.getAuthAccountId(), staff.getAccountBindingStatus(),
                staff.getBindingFailureReason(), staff.getTenant(), staff.getVersion(), doctorProfileId);
    }

    static ScheduleSnapshotResponse toScheduleResponse(DoctorSchedule schedule) {
        return new ScheduleSnapshotResponse(schedule.getId(), schedule.getDoctorProfileId(), schedule.getStaffId(),
                schedule.getDoctorName(), schedule.getDepartmentId(), schedule.getDepartmentName(),
                schedule.getScheduleDate(), schedule.getTimeSlot(), schedule.getTotalQuota(),
                schedule.getRemainingQuota(), schedule.getRegistrationFee(), schedule.getStatus(),
                schedule.getVersion());
    }

    static DoctorSummaryResponse toDoctorSummary(DoctorProfile doctor, StaffProfile staff,
            List<ScheduleSnapshotResponse> schedules) {
        return new DoctorSummaryResponse(doctor.getId(), staff.getId(), staff.getStaffNo(), staff.getName(),
                staff.getDepartmentId(), staff.getDepartmentName(), staff.getTitle(), doctor.getSpecialty(),
                doctor.getRegistrationFee(), doctor.getConsultationCapacity(), doctor.getCanRegister(),
                staff.getStatus(), schedules);
    }

    static DoctorDetailResponse toDoctorDetail(DoctorProfile doctor, StaffProfile staff,
            List<ScheduleSnapshotResponse> schedules) {
        return new DoctorDetailResponse(doctor.getId(), staff.getId(), staff.getStaffNo(), staff.getName(),
                staff.getDepartmentId(), staff.getDepartmentName(), staff.getTitle(), staff.getPhone(),
                doctor.getSpecialty(), doctor.getIntroduction(), doctor.getRegistrationFee(),
                doctor.getConsultationCapacity(), doctor.getCanRegister(), staff.getStatus(), schedules);
    }

    static MedicineResponse toMedicineResponse(MedicineCatalog medicine) {
        return new MedicineResponse(medicine.getId(), medicine.getMedicineCode(), medicine.getGenericName(),
                medicine.getTradeName(), medicine.getSpecification(), medicine.getDosageForm(), medicine.getUnit(),
                medicine.getPrice(), medicine.getStockUnit(), medicine.getStatus(), medicine.getVersion());
    }

    static MedicalItemResponse toMedicalItemResponse(MedicalItem item) {
        return new MedicalItemResponse(item.getId(), item.getItemCode(), item.getName(), item.getItemType(),
                item.getPrice(), item.getExecutionDepartmentId(), item.getExecutionDepartmentName(),
                item.getSampleRequirement(), item.getBodyPart(), item.getTreatmentInstruction(), item.getStatus(),
                item.getVersion());
    }

    static PrescriptionTemplateSummaryResponse toTemplateSummary(PrescriptionTemplate template) {
        return new PrescriptionTemplateSummaryResponse(template.getId(), template.getTemplateCode(),
                template.getName(), template.getScope(), template.getDepartmentId(), template.getDoctorProfileId(),
                template.getStatus(), template.getVersion());
    }

    static PrescriptionTemplateItemResponse toTemplateItemResponse(PrescriptionTemplateItem item) {
        return new PrescriptionTemplateItemResponse(item.getId(), item.getMedicineId(), item.getMedicineCode(),
                item.getMedicineName(), item.getSpecification(), item.getDosageForm(), item.getUnitPrice(),
                item.getQuantity(), item.getUnit(), item.getDosage(), item.getFrequency(), item.getUsageMethod(),
                item.getDays(), item.getSortOrder());
    }

    static PrescriptionTemplateDetailResponse toTemplateDetail(PrescriptionTemplate template,
            List<PrescriptionTemplateItemResponse> items) {
        return new PrescriptionTemplateDetailResponse(template.getId(), template.getTemplateCode(), template.getName(),
                template.getScope(), template.getDepartmentId(), template.getDoctorProfileId(),
                template.getDescription(), template.getStatus(), template.getVersion(), items);
    }
}
