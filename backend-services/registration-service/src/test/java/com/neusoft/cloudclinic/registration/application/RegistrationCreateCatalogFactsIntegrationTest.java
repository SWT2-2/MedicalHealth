package com.neusoft.cloudclinic.registration.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.registration.RegistrationServiceApplication;
import com.neusoft.cloudclinic.registration.domain.Registration;
import com.neusoft.cloudclinic.registration.domain.RegistrationStatus;
import com.neusoft.cloudclinic.registration.dto.CatalogScheduleSnapshot;
import com.neusoft.cloudclinic.registration.dto.CreateChargeBillCommand;
import com.neusoft.cloudclinic.registration.dto.CreateChargeBillResult;
import com.neusoft.cloudclinic.registration.dto.CreateRegistrationRequest;
import com.neusoft.cloudclinic.registration.dto.ReserveCatalogScheduleCommand;
import com.neusoft.cloudclinic.registration.dto.ReserveCatalogScheduleResult;
import com.neusoft.cloudclinic.registration.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.registration.infrastructure.catalog.CatalogServiceClient;
import com.neusoft.cloudclinic.registration.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.registration.repository.RegistrationRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@SpringBootTest(classes = {
        RegistrationServiceApplication.class,
        RegistrationCreateCatalogFactsIntegrationTest.TestClients.class
}, properties = {
        "spring.datasource.url=jdbc:h2:mem:registration-create-catalog-facts-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=none"
})
class RegistrationCreateCatalogFactsIntegrationTest {

    @Autowired
    private RegistrationApplicationService service;
    @Autowired
    private RegistrationRepository registrationRepository;
    @Autowired
    private OutboxEventRepository outboxEventRepository;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private TestCatalogClient catalogClient;
    @Autowired
    private TestBillingClient billingClient;

    @BeforeEach
    void clean() {
        outboxEventRepository.deleteAll();
        registrationRepository.deleteAll();
        catalogClient.reset();
        billingClient.reset();
    }

    @Test
    void createRegistrationPersistsCatalogScheduleFactsAndIgnoresClientSnapshots() throws Exception {
        var response = service.create(patientUser(), forgedRequest(), "idem-create-catalog-1");

        assertThat(response.departmentId()).isEqualTo(11L);
        assertThat(response.departmentName()).isEqualTo("真实内科");
        assertThat(response.doctorProfileId()).isEqualTo(31L);
        assertThat(response.doctorStaffId()).isEqualTo(41L);
        assertThat(response.doctorName()).isEqualTo("真实医生");
        assertThat(response.appointmentDate()).isEqualTo(LocalDate.now().plusDays(1));
        assertThat(response.timeSlot()).isEqualTo("MORNING");
        assertThat(response.registrationFee()).isEqualByComparingTo("35.00");
        assertThat(response.status()).isEqualTo(RegistrationStatus.WAITING_PAYMENT);

        Registration persisted = registrationRepository.findById(response.id()).orElseThrow();
        assertThat(persisted.getDepartmentId()).isEqualTo(11L);
        assertThat(persisted.getDepartmentName()).isEqualTo("真实内科");
        assertThat(persisted.getDoctorName()).isEqualTo("真实医生");
        assertThat(persisted.getRegistrationFee()).isEqualByComparingTo("35.00");
        assertThat(persisted.getChargeBillId()).isEqualTo(701L);

        assertThat(catalogClient.lastScheduleId).isEqualTo(2001L);
        assertThat(catalogClient.lastCommand.patientId()).isEqualTo(501L);
        assertThat(catalogClient.lastCommand.tenant()).isEqualTo("default");
        CreateChargeBillCommand billCommand = billingClient.lastCommand;
        assertThat(billCommand.businessId()).isEqualTo(response.id());
        assertThat(billCommand.patientId()).isEqualTo(501L);
        assertThat(billCommand.amount()).isEqualByComparingTo("35.00");

        List<OutboxEvent> events = outboxEventRepository.findByStatus(OutboxStatus.NEW);
        OutboxEvent created = events.stream()
                .filter(event -> "RegistrationCreatedEvent".equals(event.getEventType()))
                .findFirst().orElseThrow();
        JsonNode payload = objectMapper.readTree(created.getPayloadJson()).path("payload");
        assertThat(payload.path("departmentName").asText()).isEqualTo("真实内科");
        assertThat(payload.path("doctorName").asText()).isEqualTo("真实医生");
        assertThat(payload.path("registrationFee").decimalValue()).isEqualByComparingTo("35.00");
    }

    private CurrentUserInfo patientUser() {
        return new CurrentUserInfo(101L, "PATIENT", Set.of("PATIENT"), 501L, null,
                null, null, "default", 1, 1);
    }

    private CreateRegistrationRequest forgedRequest() {
        return new CreateRegistrationRequest(null, 1001L, 2001L, 99L, "伪造科室", 88L, 77L,
                "伪造医生", "主任医师", LocalDate.now(), "伪造时段", BigDecimal.ZERO);
    }

    @TestConfiguration
    static class TestClients {
        @Bean
        @Primary
        CatalogServiceClient catalogServiceClient() {
            return new TestCatalogClient();
        }

        @Bean
        @Primary
        BillingServiceClient billingServiceClient() {
            return new TestBillingClient();
        }

        @Bean
        @Primary
        PatientServiceClient patientServiceClient() {
            return new TestPatientClient();
        }
    }

    static class TestCatalogClient extends CatalogServiceClient {
        private Long lastScheduleId;
        private ReserveCatalogScheduleCommand lastCommand;

        TestCatalogClient() {
            super(null, null, null);
        }

        void reset() {
            lastScheduleId = null;
            lastCommand = null;
        }

        @Override
        public ReserveCatalogScheduleResult reserveSchedule(Long scheduleId, ReserveCatalogScheduleCommand command,
                String traceId) {
            lastScheduleId = scheduleId;
            lastCommand = command;
            return new ReserveCatalogScheduleResult(true, null,
                    new CatalogScheduleSnapshot(scheduleId, 31L, 41L, "真实医生", 11L, "真实内科",
                            LocalDate.now().plusDays(1), "MORNING", 30, 8,
                            new BigDecimal("35.00"), "OPEN", 6L));
        }
    }

    static class TestBillingClient extends BillingServiceClient {
        private CreateChargeBillCommand lastCommand;

        TestBillingClient() {
            super(null, null, null);
        }

        void reset() {
            lastCommand = null;
        }

        @Override
        public CreateChargeBillResult createRegistrationBill(CreateChargeBillCommand command, String traceId) {
            lastCommand = command;
            return new CreateChargeBillResult(701L, "UNPAID", true);
        }
    }

    static class TestPatientClient extends PatientServiceClient {
        TestPatientClient() {
            super(null, null);
        }

        @Override
        public void bindPreConsultationToRegistration(Long preConsultationSessionId, Long registrationId,
                String traceId) {
        }
    }
}
