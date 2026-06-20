package com.neusoft.cloudclinic.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.Department;
import com.neusoft.cloudclinic.catalog.domain.DepartmentType;
import com.neusoft.cloudclinic.catalog.domain.DoctorProfile;
import com.neusoft.cloudclinic.catalog.domain.DoctorSchedule;
import com.neusoft.cloudclinic.catalog.domain.ScheduleSuggestionDraft;
import com.neusoft.cloudclinic.catalog.domain.ScheduleSuggestionItem;
import com.neusoft.cloudclinic.catalog.domain.ScheduleSuggestionItemStatus;
import com.neusoft.cloudclinic.catalog.domain.ScheduleSuggestionStatus;
import com.neusoft.cloudclinic.catalog.domain.StaffProfile;
import com.neusoft.cloudclinic.catalog.domain.StaffRole;
import com.neusoft.cloudclinic.catalog.domain.StaffStatus;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionApplyRequest;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionCreateRequest;
import com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionItemPatchRequest;
import com.neusoft.cloudclinic.catalog.infrastructure.ai.AiSceneClient;
import com.neusoft.cloudclinic.catalog.infrastructure.ai.AiSceneInvokeResponse;
import com.neusoft.cloudclinic.catalog.repository.DepartmentRepository;
import com.neusoft.cloudclinic.catalog.repository.DoctorProfileRepository;
import com.neusoft.cloudclinic.catalog.repository.DoctorScheduleRepository;
import com.neusoft.cloudclinic.catalog.repository.ScheduleSuggestionDraftRepository;
import com.neusoft.cloudclinic.catalog.repository.ScheduleSuggestionItemRepository;
import com.neusoft.cloudclinic.catalog.repository.StaffProfileRepository;
import com.neusoft.cloudclinic.common.domain.OperationAudit;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.OperationAuditRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ScheduleSuggestionApplicationServiceTest {

    private final ScheduleSuggestionDraftRepository draftRepository = mock(ScheduleSuggestionDraftRepository.class);
    private final ScheduleSuggestionItemRepository itemRepository = mock(ScheduleSuggestionItemRepository.class);
    private final DoctorScheduleRepository scheduleRepository = mock(DoctorScheduleRepository.class);
    private final DoctorProfileRepository doctorProfileRepository = mock(DoctorProfileRepository.class);
    private final StaffProfileRepository staffProfileRepository = mock(StaffProfileRepository.class);
    private final DepartmentRepository departmentRepository = mock(DepartmentRepository.class);
    private final OperationAuditRepository operationAuditRepository = mock(OperationAuditRepository.class);
    private final CatalogOutboxEventPublisher outboxEventPublisher = mock(CatalogOutboxEventPublisher.class);
    private final AiSceneClient aiSceneClient = mock(AiSceneClient.class);
    private final ScheduleSuggestionApplicationService service = new ScheduleSuggestionApplicationService(
            draftRepository, itemRepository, scheduleRepository, doctorProfileRepository, staffProfileRepository,
            departmentRepository, operationAuditRepository, outboxEventPublisher, aiSceneClient, new ObjectMapper());

    @Test
    void createListAndApplyDraftWritesSchedulesAuditAndOutbox() {
        LocalDate date = LocalDate.now().plusDays(1);
        stubCatalog(date);
        stubAi();
        when(draftRepository.save(any(ScheduleSuggestionDraft.class))).thenAnswer(invocation -> {
            ScheduleSuggestionDraft draft = invocation.getArgument(0);
            setId(draft, 501L);
            return draft;
        });
        when(itemRepository.saveAll(any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            List<ScheduleSuggestionItem> items = (List<ScheduleSuggestionItem>) invocation.getArgument(0);
            long id = 601L;
            for (ScheduleSuggestionItem item : items) {
                setId(item, id++);
            }
            when(itemRepository.findByDraftIdOrderByScheduleDateAscTimeSlotAscDoctorProfileIdAsc(501L))
                    .thenReturn(items);
            return items;
        });
        when(scheduleRepository.save(any(DoctorSchedule.class))).thenAnswer(invocation -> {
            DoctorSchedule schedule = invocation.getArgument(0);
            setId(schedule, 701L);
            return schedule;
        });

        var created = service.createScheduleSuggestion(request(date), staffUser());
        when(draftRepository.findByDepartmentIdOrderByCreatedAtDesc(10L)).thenReturn(List.of(draft(created)));
        when(draftRepository.findById(501L)).thenReturn(Optional.of(draft(created)));

        var listed = service.list(staffUser(), 10L);
        var applied = service.apply(501L, new ScheduleSuggestionApplyRequest("accept", null, true), staffUser());

        assertThat(created.status()).isEqualTo(ScheduleSuggestionStatus.READY_FOR_REVIEW);
        assertThat(created.aiRecordId()).isEqualTo(901L);
        assertThat(created.items()).hasSize(2);
        assertThat(created.items()).allSatisfy(item ->
                assertThat(item.itemStatus()).isEqualTo(ScheduleSuggestionItemStatus.PENDING));
        assertThat(listed).hasSize(1);
        assertThat(applied.status()).isEqualTo(ScheduleSuggestionStatus.APPLIED);
        assertThat(applied.items()).allSatisfy(item -> assertThat(item.appliedScheduleId()).isEqualTo(701L));
        verify(operationAuditRepository, times(2)).save(any(OperationAudit.class));
        verify(outboxEventPublisher).publish(eq("ScheduleSuggestionAppliedEvent"), eq("ScheduleSuggestionDraft"),
                eq(501L), any(), eq("catalog.schedule-suggestion.applied.v1"), anyMap());
    }

    @Test
    void applyDraftRejectsUniqueScheduleConflict() {
        LocalDate date = LocalDate.now().plusDays(1);
        ScheduleSuggestionDraft draft = draft(501L, date);
        ScheduleSuggestionItem item = item(601L, date);
        when(draftRepository.findById(501L)).thenReturn(Optional.of(draft));
        when(itemRepository.findByDraftIdOrderByScheduleDateAscTimeSlotAscDoctorProfileIdAsc(501L))
                .thenReturn(List.of(item));
        when(scheduleRepository.existsByDoctorProfileIdAndDepartmentIdAndScheduleDateAndTimeSlot(
                item.getDoctorProfileId(), item.getDepartmentId(), item.getScheduleDate(), item.getTimeSlot()))
                .thenReturn(true);

        assertThatThrownBy(() -> service.apply(501L, new ScheduleSuggestionApplyRequest("accept", null, true),
                staffUser())).isInstanceOf(BusinessException.class);
    }

    @Test
    void conflictCheckEditAndPartialApplyUsesSelectedItems() {
        LocalDate date = LocalDate.now().plusDays(1);
        ScheduleSuggestionDraft draft = draft(501L, date);
        ScheduleSuggestionItem conflict = item(601L, date);
        ScheduleSuggestionItem clean = item(602L, date.plusDays(1));
        when(draftRepository.findById(501L)).thenReturn(Optional.of(draft));
        when(itemRepository.findById(601L)).thenReturn(Optional.of(conflict));
        when(itemRepository.findByDraftIdOrderByScheduleDateAscTimeSlotAscDoctorProfileIdAsc(501L))
                .thenReturn(List.of(conflict, clean));
        when(scheduleRepository.existsByDoctorProfileIdAndDepartmentIdAndScheduleDateAndTimeSlot(
                conflict.getDoctorProfileId(), conflict.getDepartmentId(), conflict.getScheduleDate(),
                conflict.getTimeSlot())).thenReturn(true);
        when(scheduleRepository.save(any(DoctorSchedule.class))).thenAnswer(invocation -> {
            DoctorSchedule schedule = invocation.getArgument(0);
            setId(schedule, 801L);
            return schedule;
        });

        var checked = service.checkConflicts(staffUser(), 501L);
        var edited = service.updateItem(501L, 601L,
                new ScheduleSuggestionItemPatchRequest(null, null, null, null, null, true, "管理员排除冲突项"),
                staffUser());
        var applied = service.apply(501L, new ScheduleSuggestionApplyRequest("partial accept", List.of(602L), false),
                staffUser());

        assertThat(checked.conflictCount()).isEqualTo(1);
        assertThat(checked.conflicts()).first()
                .extracting("itemStatus")
                .isEqualTo(ScheduleSuggestionItemStatus.CONFLICT);
        assertThat(edited.items()).filteredOn(item -> item.id().equals(601L)).first()
                .extracting("itemStatus")
                .isEqualTo(ScheduleSuggestionItemStatus.EXCLUDED);
        assertThat(applied.status()).isEqualTo(ScheduleSuggestionStatus.APPLIED);
        assertThat(applied.items()).filteredOn(item -> item.id().equals(602L)).first()
                .extracting("itemStatus", "appliedScheduleId")
                .containsExactly(ScheduleSuggestionItemStatus.APPLIED, 801L);
    }

    @Test
    void nonAdminCannotManageAiScheduleSuggestions() {
        LocalDate date = LocalDate.now().plusDays(1);

        assertThatThrownBy(() -> service.createScheduleSuggestion(request(date), doctorUser()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.list(doctorUser(), 10L))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.get(doctorUser(), 501L))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.checkConflicts(doctorUser(), 501L))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.updateItem(501L, 601L,
                new ScheduleSuggestionItemPatchRequest(null, null, null, null, null, true, "医生越权"),
                doctorUser())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.apply(501L, new ScheduleSuggestionApplyRequest("越权应用", null, true),
                doctorUser())).isInstanceOf(BusinessException.class);

        verify(draftRepository, never()).findById(501L);
        verify(departmentRepository, never()).findById(10L);
        verifyNoAiCall();
    }

    private void stubCatalog(LocalDate date) {
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(department()));
        when(doctorProfileRepository.findById(20L)).thenReturn(Optional.of(doctor()));
        when(staffProfileRepository.findById(30L)).thenReturn(Optional.of(staff()));
    }

    private void stubAi() {
        when(aiSceneClient.invoke(eq("SCHEDULE_SUGGESTION"), eq("SCHEDULE_SUGGESTION_DRAFT"), eq("501"),
                eq(301L), anyMap(), eq(false)))
                .thenReturn(new AiSceneInvokeResponse(901L, "AIR901", "SCHEDULE_SUGGESTION", "COMPLETED",
                        "SYNC", "schedule-suggestion-v1", false,
                        Map.of("strategy", "balanced"), List.of(), Map.of()));
    }

    private ScheduleSuggestionCreateRequest request(LocalDate date) {
        ScheduleSuggestionCreateRequest request = new ScheduleSuggestionCreateRequest();
        request.setDepartmentId(10L);
        request.setStartDate(date);
        request.setEndDate(date);
        request.setDoctorProfileIds(List.of(20L));
        request.setConstraints(Map.of("historicalVisits", 12));
        return request;
    }

    private ScheduleSuggestionDraft draft(com.neusoft.cloudclinic.catalog.dto.ScheduleSuggestionResponse response) {
        return draft(response.id(), response.startDate());
    }

    private ScheduleSuggestionDraft draft(Long id, LocalDate date) {
        ScheduleSuggestionDraft draft = new ScheduleSuggestionDraft();
        setId(draft, id);
        draft.setDraftNo("SSD501");
        draft.setDepartmentId(10L);
        draft.setDepartmentName("内科");
        draft.setStartDate(date);
        draft.setEndDate(date);
        draft.setStatus(ScheduleSuggestionStatus.READY_FOR_REVIEW);
        draft.setAiRecordId(901L);
        return draft;
    }

    private ScheduleSuggestionItem item(Long id, LocalDate date) {
        ScheduleSuggestionItem item = new ScheduleSuggestionItem();
        setId(item, id);
        item.setDraftId(501L);
        item.setDoctorProfileId(20L);
        item.setStaffId(30L);
        item.setDoctorName("王医生");
        item.setDepartmentId(10L);
        item.setDepartmentName("内科");
        item.setScheduleDate(date);
        item.setTimeSlot(com.neusoft.cloudclinic.catalog.domain.ScheduleTimeSlot.MORNING);
        item.setTotalQuota(20);
        item.setRegistrationFee(new BigDecimal("25.00"));
        item.setItemStatus(ScheduleSuggestionItemStatus.PENDING);
        return item;
    }

    private Department department() {
        Department department = new Department();
        setId(department, 10L);
        department.setCode("DEPT-IM");
        department.setName("内科");
        department.setDepartmentType(DepartmentType.CLINICAL);
        department.setStatus(CatalogStatus.ENABLED);
        return department;
    }

    private DoctorProfile doctor() {
        DoctorProfile doctor = new DoctorProfile();
        setId(doctor, 20L);
        doctor.setStaffId(30L);
        doctor.setCanRegister(true);
        doctor.setConsultationCapacity(20);
        doctor.setRegistrationFee(new BigDecimal("25.00"));
        return doctor;
    }

    private StaffProfile staff() {
        StaffProfile staff = new StaffProfile();
        setId(staff, 30L);
        staff.setStaffNo("DOC-001");
        staff.setName("王医生");
        staff.setStaffRole(StaffRole.DOCTOR);
        staff.setDepartmentId(10L);
        staff.setDepartmentName("内科");
        staff.setStatus(StaffStatus.ACTIVE);
        return staff;
    }

    private CurrentUserInfo staffUser() {
        return new CurrentUserInfo(2L, "ADMIN", Set.of("ADMIN"), null,
                301L, 10L, 21L, "default", 1L, 1L);
    }

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(3L, "DOCTOR", Set.of("DOCTOR"), null,
                302L, 10L, 20L, "default", 1L, 1L);
    }

    private void verifyNoAiCall() {
        verify(aiSceneClient, never()).invoke(any(), any(), any(), any(), anyMap(), anyBoolean());
    }

    private void setId(Object entity, Long id) {
        try {
            Field field = entity.getClass().getSuperclass().getDeclaredField("id");
            field.setAccessible(true);
            field.set(entity, id);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
