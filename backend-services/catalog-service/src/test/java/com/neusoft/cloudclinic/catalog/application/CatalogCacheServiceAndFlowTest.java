package com.neusoft.cloudclinic.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.neusoft.cloudclinic.catalog.domain.CatalogStatus;
import com.neusoft.cloudclinic.catalog.domain.Department;
import com.neusoft.cloudclinic.catalog.domain.DepartmentType;
import com.neusoft.cloudclinic.catalog.domain.MedicalItem;
import com.neusoft.cloudclinic.catalog.domain.MedicalItemType;
import com.neusoft.cloudclinic.catalog.domain.MedicineCatalog;
import com.neusoft.cloudclinic.catalog.dto.DepartmentRequest;
import com.neusoft.cloudclinic.catalog.dto.DepartmentResponse;
import com.neusoft.cloudclinic.catalog.dto.MedicalItemRequest;
import com.neusoft.cloudclinic.catalog.dto.MedicalItemResponse;
import com.neusoft.cloudclinic.catalog.dto.MedicineCatalogRequest;
import com.neusoft.cloudclinic.catalog.dto.MedicineResponse;
import com.neusoft.cloudclinic.catalog.repository.DepartmentRepository;
import com.neusoft.cloudclinic.catalog.repository.MedicalItemRepository;
import com.neusoft.cloudclinic.catalog.repository.MedicineCatalogRepository;
import com.neusoft.cloudclinic.catalog.repository.PrescriptionTemplateItemRepository;
import com.neusoft.cloudclinic.catalog.repository.PrescriptionTemplateRepository;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.cache.RedisCacheProperties;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@ExtendWith(MockitoExtension.class)
class CatalogCacheServiceAndFlowTest {

    private static final CurrentUserInfo ADMIN = new CurrentUserInfo(1L, "ADMIN", Set.of("ADMIN"),
            null, null, null, null, "default", 0L, 0L);

    private static final String DEPARTMENT_ALL_KEY = "cloudclinic:catalog:departments:ALL";
    private static final String DEPARTMENT_ENABLED_KEY = "cloudclinic:catalog:departments:ENABLED";
    private static final String DEPARTMENT_DISABLED_KEY = "cloudclinic:catalog:departments:DISABLED";
    private static final String MEDICINE_KEY = "cloudclinic:catalog:medicine:11";
    private static final String MEDICINE_MISSING_KEY = "cloudclinic:catalog:medicine:404";
    private static final String MEDICAL_ITEM_KEY = "cloudclinic:catalog:medical-item:21";
    private static final String MEDICAL_ITEM_MISSING_KEY = "cloudclinic:catalog:medical-item:22";
    private static final String NULL_PLACEHOLDER = "__NULL__";

    @Mock
    private DepartmentRepository departmentRepository;
    @Mock
    private MedicineCatalogRepository medicineRepository;
    @Mock
    private MedicalItemRepository medicalItemRepository;
    @Mock
    private PrescriptionTemplateRepository templateRepository;
    @Mock
    private PrescriptionTemplateItemRepository templateItemRepository;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;

    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void departmentListMissBackfillsAllKeyWithJitteredTtlAndHitSkipsDatabase() throws Exception {
        CatalogCacheService cache = redisCache();
        DepartmentApplicationService service = new DepartmentApplicationService(departmentRepository, cache);
        Department department = department(7L, "DEP-OPD", "门诊部", CatalogStatus.ENABLED, 1);
        when(valueOperations.get(DEPARTMENT_ALL_KEY)).thenReturn(null);
        when(departmentRepository.findAll()).thenReturn(List.of(department));

        List<DepartmentResponse> loaded = service.listDepartments(null);

        assertThat(loaded).extracting(DepartmentResponse::id).containsExactly(7L);
        assertThat(loaded).extracting(DepartmentResponse::code).containsExactly("DEP-OPD");

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(valueOperations).set(keyCaptor.capture(), payloadCaptor.capture(), ttlCaptor.capture());
        assertThat(keyCaptor.getValue()).isEqualTo(DEPARTMENT_ALL_KEY);
        assertThat(ttlCaptor.getValue().toSeconds()).isBetween(1800L, 1980L);
        assertThat(objectMapper.readValue(payloadCaptor.getValue(),
                new TypeReference<List<DepartmentResponse>>() {
                })).containsExactlyElementsOf(loaded);

        clearInvocations(departmentRepository, valueOperations);
        when(valueOperations.get(DEPARTMENT_ALL_KEY)).thenReturn(payloadCaptor.getValue());

        assertThat(service.listDepartments(null)).containsExactlyElementsOf(loaded);

        verifyNoInteractions(departmentRepository);
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void departmentListUsesStatusSpecificKeyAndCachesEmptyResultAsHit() {
        CatalogCacheService cache = redisCache();
        DepartmentApplicationService service = new DepartmentApplicationService(departmentRepository, cache);
        when(valueOperations.get(DEPARTMENT_DISABLED_KEY)).thenReturn(null);
        when(departmentRepository.findByStatusOrderBySortOrderAscNameAsc(CatalogStatus.DISABLED))
                .thenReturn(List.of());

        assertThat(service.listDepartments(CatalogStatus.DISABLED)).isEmpty();
        verify(valueOperations).set(eq(DEPARTMENT_DISABLED_KEY), eq("[]"), any(Duration.class));

        clearInvocations(departmentRepository, valueOperations);
        when(valueOperations.get(DEPARTMENT_DISABLED_KEY)).thenReturn("[]");

        assertThat(service.listDepartments(CatalogStatus.DISABLED)).isEmpty();
        verifyNoInteractions(departmentRepository);
    }

    @Test
    void createAndUpdateDepartmentEvictAllThreeDepartmentKeysOnlyAfterCommit() {
        CatalogCacheService cache = redisCache();
        DepartmentApplicationService service = new DepartmentApplicationService(departmentRepository, cache);
        Department saved = department(9L, "DEP-NEW", "新科室", CatalogStatus.ENABLED, 2);
        when(departmentRepository.existsByCode("DEP-NEW")).thenReturn(false);
        when(departmentRepository.save(any(Department.class))).thenReturn(saved);

        executeAndTriggerAfterCommit(
                () -> service.createDepartment(departmentRequest("DEP-NEW", "新科室", CatalogStatus.ENABLED), ADMIN),
                () -> verify(redisTemplate, never()).delete(anyCollection()));

        ArgumentCaptor<Collection<String>> keysCaptor = keysCaptor();
        verify(redisTemplate).delete(keysCaptor.capture());
        assertThat(keysCaptor.getValue()).containsExactly(
                DEPARTMENT_ALL_KEY, DEPARTMENT_ENABLED_KEY, DEPARTMENT_DISABLED_KEY);
        clearInvocations(redisTemplate);

        Department existing = department(9L, "DEP-NEW", "旧名称", CatalogStatus.ENABLED, 2);
        when(departmentRepository.findById(9L)).thenReturn(Optional.of(existing));
        when(departmentRepository.findByCode("DEP-NEW")).thenReturn(Optional.of(existing));

        executeAndTriggerAfterCommit(
                () -> service.updateDepartment(9L, departmentRequest("DEP-NEW", "新名称", CatalogStatus.ENABLED), ADMIN),
                () -> verify(redisTemplate, never()).delete(anyCollection()));

        ArgumentCaptor<Collection<String>> updateKeysCaptor = keysCaptor();
        verify(redisTemplate).delete(updateKeysCaptor.capture());
        assertThat(updateKeysCaptor.getValue()).containsExactly(
                DEPARTMENT_ALL_KEY, DEPARTMENT_ENABLED_KEY, DEPARTMENT_DISABLED_KEY);
    }

    @Test
    void medicineDetailMissBackfillsJitteredTtlAndHitSkipsDatabase() throws Exception {
        CatalogCacheService cache = redisCache();
        CatalogMaintenanceService service = maintenanceService(cache);
        MedicineCatalog medicine = medicine(11L, "MED-001", "阿莫西林", CatalogStatus.ENABLED);
        when(valueOperations.get(MEDICINE_KEY)).thenReturn(null);
        when(medicineRepository.findById(11L)).thenReturn(Optional.of(medicine));

        MedicineResponse loaded = service.getMedicine(11L);

        assertThat(loaded.id()).isEqualTo(11L);
        assertThat(loaded.genericName()).isEqualTo("阿莫西林");

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(valueOperations).set(eq(MEDICINE_KEY), payloadCaptor.capture(), ttlCaptor.capture());
        assertThat(ttlCaptor.getValue().toSeconds()).isBetween(900L, 990L);
        assertThat(objectMapper.readValue(payloadCaptor.getValue(), MedicineResponse.class)).isEqualTo(loaded);

        clearInvocations(medicineRepository, valueOperations);
        when(valueOperations.get(MEDICINE_KEY)).thenReturn(payloadCaptor.getValue());

        assertThat(service.findMedicine(11L)).isEqualTo(loaded);
        assertThat(service.getMedicine(11L)).isEqualTo(loaded);
        verifyNoInteractions(medicineRepository);
    }

    @Test
    void missingMedicineCachesShortNullPlaceholderAndStillRaisesNotFound() {
        CatalogCacheService cache = redisCache();
        CatalogMaintenanceService service = maintenanceService(cache);
        when(valueOperations.get(MEDICINE_MISSING_KEY)).thenReturn(null);
        when(medicineRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getMedicine(404L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(service.findMedicine(404L)).isNull();
        verify(valueOperations, times(2)).set(eq(MEDICINE_MISSING_KEY), eq(NULL_PLACEHOLDER),
                eq(Duration.ofSeconds(60L)));

        clearInvocations(medicineRepository, valueOperations);
        when(valueOperations.get(MEDICINE_MISSING_KEY)).thenReturn(NULL_PLACEHOLDER);

        assertThat(service.findMedicine(404L)).isNull();
        assertThatThrownBy(() -> service.getMedicine(404L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);
        verifyNoInteractions(medicineRepository);
    }

    @Test
    void medicalItemDetailBackfillsJitteredTtlAndMissingItemCachesNullPlaceholder() throws Exception {
        CatalogCacheService cache = redisCache();
        CatalogMaintenanceService service = maintenanceService(cache);
        MedicalItem item = medicalItem(21L, "ITEM-CT", "CT检查", MedicalItemType.EXAMINATION, CatalogStatus.ENABLED);
        when(valueOperations.get(MEDICAL_ITEM_KEY)).thenReturn(null);
        when(medicalItemRepository.findById(21L)).thenReturn(Optional.of(item));

        MedicalItemResponse loaded = service.getMedicalItem(21L);

        assertThat(loaded.id()).isEqualTo(21L);
        assertThat(loaded.itemCode()).isEqualTo("ITEM-CT");

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(valueOperations).set(eq(MEDICAL_ITEM_KEY), payloadCaptor.capture(), ttlCaptor.capture());
        assertThat(ttlCaptor.getValue().toSeconds()).isBetween(900L, 990L);
        assertThat(objectMapper.readValue(payloadCaptor.getValue(), MedicalItemResponse.class)).isEqualTo(loaded);

        clearInvocations(medicalItemRepository, valueOperations);
        when(valueOperations.get(MEDICAL_ITEM_KEY)).thenReturn(payloadCaptor.getValue());

        assertThat(service.getMedicalItem(21L)).isEqualTo(loaded);
        verifyNoInteractions(medicalItemRepository);

        when(valueOperations.get(MEDICAL_ITEM_MISSING_KEY)).thenReturn(NULL_PLACEHOLDER);
        assertThatThrownBy(() -> service.getMedicalItem(22L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);
        verifyNoInteractions(medicalItemRepository);
    }

    @Test
    void createUpdateAndDisableMedicineEvictMedicineKeyOnlyAfterCommit() {
        CatalogCacheService cache = redisCache();
        CatalogMaintenanceService service = maintenanceService(cache);
        MedicineCatalog saved = medicine(100L, "MED-100", "布洛芬", CatalogStatus.ENABLED);
        when(medicineRepository.save(any(MedicineCatalog.class))).thenReturn(saved);

        executeAndTriggerAfterCommit(
                () -> service.createMedicine(
                        new MedicineCatalogRequest("MED-100", "布洛芬", null, null, null, null,
                                new BigDecimal("12.50"), null, CatalogStatus.ENABLED), ADMIN),
                () -> verify(redisTemplate, never()).delete(anyString()));
        verify(redisTemplate).delete("cloudclinic:catalog:medicine:100");
        clearInvocations(redisTemplate);

        MedicineCatalog existing = medicine(100L, "MED-100", "布洛芬", CatalogStatus.ENABLED);
        when(medicineRepository.findById(100L)).thenReturn(Optional.of(existing));

        executeAndTriggerAfterCommit(
                () -> service.updateMedicine(100L,
                        new MedicineCatalogRequest("MED-100", "布洛芬缓释", null, null, null, null,
                                new BigDecimal("15.00"), null, CatalogStatus.ENABLED), ADMIN),
                () -> verify(redisTemplate, never()).delete(anyString()));
        verify(redisTemplate).delete("cloudclinic:catalog:medicine:100");
        clearInvocations(redisTemplate);

        executeAndTriggerAfterCommit(() -> service.disableMedicine(100L, ADMIN),
                () -> verify(redisTemplate, never()).delete(anyString()));
        assertThat(existing.getStatus()).isEqualTo(CatalogStatus.DISABLED);
        verify(redisTemplate).delete("cloudclinic:catalog:medicine:100");
    }

    @Test
    void createUpdateAndDisableMedicalItemEvictItemKeyOnlyAfterCommit() {
        CatalogCacheService cache = redisCache();
        CatalogMaintenanceService service = maintenanceService(cache);
        MedicalItem saved = medicalItem(200L, "ITEM-200", "血常规", MedicalItemType.LAB_TEST, CatalogStatus.ENABLED);
        when(medicalItemRepository.save(any(MedicalItem.class))).thenReturn(saved);

        executeAndTriggerAfterCommit(
                () -> service.createMedicalItem(
                        new MedicalItemRequest("ITEM-200", "血常规", MedicalItemType.LAB_TEST, new BigDecimal("30.00"),
                                null, null, null, null, null, CatalogStatus.ENABLED), ADMIN),
                () -> verify(redisTemplate, never()).delete(anyString()));
        verify(redisTemplate).delete("cloudclinic:catalog:medical-item:200");
        clearInvocations(redisTemplate);

        MedicalItem existing = medicalItem(200L, "ITEM-200", "血常规", MedicalItemType.LAB_TEST,
                CatalogStatus.ENABLED);
        when(medicalItemRepository.findById(200L)).thenReturn(Optional.of(existing));

        executeAndTriggerAfterCommit(
                () -> service.updateMedicalItem(200L,
                        new MedicalItemRequest("ITEM-200", "血常规全套", MedicalItemType.LAB_TEST,
                                new BigDecimal("45.00"), null, null, null, null, null, CatalogStatus.ENABLED),
                        ADMIN),
                () -> verify(redisTemplate, never()).delete(anyString()));
        verify(redisTemplate).delete("cloudclinic:catalog:medical-item:200");
        clearInvocations(redisTemplate);

        executeAndTriggerAfterCommit(() -> service.disableMedicalItem(200L, ADMIN),
                () -> verify(redisTemplate, never()).delete(anyString()));
        assertThat(existing.getStatus()).isEqualTo(CatalogStatus.DISABLED);
        verify(redisTemplate).delete("cloudclinic:catalog:medical-item:200");
    }

    @Test
    void redisRuntimeFailuresDegradeToDatabaseFallbackWithoutThrowing() {
        CatalogCacheService cache = redisCache();
        DepartmentApplicationService departmentService = new DepartmentApplicationService(departmentRepository, cache);
        CatalogMaintenanceService service = maintenanceService(cache);
        Department department = department(7L, "DEP-OPD", "门诊部", CatalogStatus.ENABLED, 1);
        MedicineCatalog medicine = medicine(11L, "MED-001", "阿莫西林", CatalogStatus.ENABLED);
        MedicalItem item = medicalItem(21L, "ITEM-CT", "CT检查", MedicalItemType.EXAMINATION, CatalogStatus.ENABLED);
        when(departmentRepository.findAll()).thenReturn(List.of(department));
        when(medicineRepository.findById(11L)).thenReturn(Optional.of(medicine));
        when(medicalItemRepository.findById(21L)).thenReturn(Optional.of(item));
        when(valueOperations.get(anyString())).thenThrow(new RuntimeException("redis down"));
        doThrow(new RuntimeException("redis down"))
                .when(valueOperations).set(anyString(), anyString(), any(Duration.class));
        when(redisTemplate.delete(anyString())).thenThrow(new RuntimeException("redis down"));
        when(redisTemplate.delete(anyCollection())).thenThrow(new RuntimeException("redis down"));

        assertThat(departmentService.listDepartments(null)).extracting(DepartmentResponse::id).containsExactly(7L);
        assertThat(service.getMedicine(11L).genericName()).isEqualTo("阿莫西林");
        assertThat(service.getMedicalItem(21L).itemCode()).isEqualTo("ITEM-CT");

        cache.evictMedicine(11L);
        cache.evictMedicalItem(21L);
        cache.evictAllDepartments();
    }

    @Test
    void disabledCacheAndCompatibilityConstructorsNeverTouchRedis() {
        CatalogCacheService cache = new CatalogCacheService(providerOf(redisTemplate), objectMapper,
                new RedisCacheProperties());
        DepartmentApplicationService departmentService = new DepartmentApplicationService(departmentRepository, cache);
        CatalogMaintenanceService service = maintenanceService(cache);
        when(departmentRepository.findAll()).thenReturn(List.of());
        when(medicineRepository.findById(11L)).thenReturn(Optional.empty());
        when(medicalItemRepository.findById(21L)).thenReturn(Optional.empty());

        assertThat(departmentService.listDepartments(null)).isEmpty();
        assertThatThrownBy(() -> service.getMedicine(11L)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.getMedicalItem(21L)).isInstanceOf(BusinessException.class);
        cache.evictMedicine(11L);
        cache.evictMedicalItem(21L);
        cache.evictAllDepartments();
        assertThat(cache.getDepartments(null)).isNull();
        assertThat(cache.getOrLoadNullableMedicine(11L, () -> null)).isNull();
        assertThat(cache.getOrLoadNullableMedicalItem(21L, () -> null)).isNull();

        DepartmentApplicationService legacyDepartmentService = new DepartmentApplicationService(departmentRepository);
        CatalogMaintenanceService legacyService = new CatalogMaintenanceService(medicineRepository,
                medicalItemRepository, templateRepository, templateItemRepository);
        assertThat(legacyDepartmentService.listDepartments(null)).isEmpty();
        assertThatThrownBy(() -> legacyService.getMedicine(11L)).isInstanceOf(BusinessException.class);
        assertThat(legacyService.findMedicine(11L)).isNull();

        verifyNoInteractions(redisTemplate, valueOperations);
    }

    private CatalogMaintenanceService maintenanceService(CatalogCacheService cache) {
        return new CatalogMaintenanceService(medicineRepository, medicalItemRepository, templateRepository,
                templateItemRepository, cache);
    }

    private CatalogCacheService redisCache() {
        RedisCacheProperties properties = new RedisCacheProperties();
        properties.setEnabled(true);
        return new CatalogCacheService(providerOf(redisTemplate), objectMapper, properties);
    }

    private void executeAndTriggerAfterCommit(Runnable action, Runnable beforeCommitAssertion) {
        TransactionSynchronizationManager.initSynchronization();
        try {
            action.run();
            beforeCommitAssertion.run();
            List<TransactionSynchronization> synchronizations =
                    new ArrayList<>(TransactionSynchronizationManager.getSynchronizations());
            assertThat(synchronizations).isNotEmpty();
            synchronizations.forEach(TransactionSynchronization::afterCommit);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private ArgumentCaptor<Collection<String>> keysCaptor() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<String>> captor = ArgumentCaptor.forClass(Collection.class);
        return captor;
    }

    private Department department(Long id, String code, String name, CatalogStatus status, Integer sortOrder) {
        Department department = new Department();
        ReflectionTestUtils.setField(department, "id", id);
        department.setCode(code);
        department.setName(name);
        department.setDepartmentType(DepartmentType.CLINICAL);
        department.setSortOrder(sortOrder);
        department.setStatus(status);
        department.setTriageEnabled(Boolean.TRUE);
        return department;
    }

    private MedicineCatalog medicine(Long id, String code, String genericName, CatalogStatus status) {
        MedicineCatalog medicine = new MedicineCatalog();
        ReflectionTestUtils.setField(medicine, "id", id);
        medicine.setMedicineCode(code);
        medicine.setGenericName(genericName);
        medicine.setPrice(new BigDecimal("12.50"));
        medicine.setStatus(status);
        return medicine;
    }

    private MedicalItem medicalItem(Long id, String code, String name, MedicalItemType itemType,
            CatalogStatus status) {
        MedicalItem item = new MedicalItem();
        ReflectionTestUtils.setField(item, "id", id);
        item.setItemCode(code);
        item.setName(name);
        item.setItemType(itemType);
        item.setStatus(status);
        return item;
    }

    private DepartmentRequest departmentRequest(String code, String name, CatalogStatus status) {
        DepartmentRequest request = new DepartmentRequest();
        request.setCode(code);
        request.setName(name);
        request.setDepartmentType(DepartmentType.CLINICAL);
        request.setSortOrder(1);
        request.setStatus(status);
        return request;
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        return new ObjectProvider<>() {
            @Override
            public T getObject() {
                return value;
            }

            @Override
            public T getIfAvailable() {
                return value;
            }

            @Override
            public T getIfUnique() {
                return value;
            }
        };
    }
}
