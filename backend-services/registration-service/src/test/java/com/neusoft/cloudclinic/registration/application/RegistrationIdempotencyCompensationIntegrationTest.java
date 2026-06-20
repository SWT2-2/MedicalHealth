package com.neusoft.cloudclinic.registration.application;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.repository.IdempotencyRecordRepository;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.registration.RegistrationServiceApplication;
import com.neusoft.cloudclinic.registration.domain.QueueTicket;
import com.neusoft.cloudclinic.registration.domain.QueueTicketStatus;
import com.neusoft.cloudclinic.registration.domain.Registration;
import com.neusoft.cloudclinic.registration.domain.RegistrationPaymentStatus;
import com.neusoft.cloudclinic.registration.domain.RegistrationStatus;
import com.neusoft.cloudclinic.registration.dto.CancelChargeBillResult;
import com.neusoft.cloudclinic.registration.dto.CancelRegistrationRequest;
import com.neusoft.cloudclinic.registration.dto.CatalogScheduleSnapshot;
import com.neusoft.cloudclinic.registration.dto.CreateChargeBillCommand;
import com.neusoft.cloudclinic.registration.dto.CreateChargeBillResult;
import com.neusoft.cloudclinic.registration.dto.CreateRegistrationRequest;
import com.neusoft.cloudclinic.registration.dto.ReserveCatalogScheduleCommand;
import com.neusoft.cloudclinic.registration.dto.ReserveCatalogScheduleResult;
import com.neusoft.cloudclinic.registration.infrastructure.billing.BillingServiceClient;
import com.neusoft.cloudclinic.registration.infrastructure.catalog.CatalogServiceClient;
import com.neusoft.cloudclinic.registration.infrastructure.patient.PatientServiceClient;
import com.neusoft.cloudclinic.registration.repository.QueueTicketRepository;
import com.neusoft.cloudclinic.registration.repository.RegistrationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = {
        RegistrationServiceApplication.class,
        RegistrationIdempotencyCompensationIntegrationTest.TestClients.class
}, properties = {
        "spring.datasource.url=jdbc:h2:mem:registration-idempotency-compensation-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=none"
})
class RegistrationIdempotencyCompensationIntegrationTest {

    @Autowired
    private RegistrationApplicationService service;
    @Autowired
    private RegistrationRepository registrationRepository;
    @Autowired
    private QueueTicketRepository queueTicketRepository;
    @Autowired
    private OutboxEventRepository outboxEventRepository;
    @Autowired
    private IdempotencyRecordRepository idempotencyRecordRepository;
    @Autowired
    private TestBillingClient billingClient;
    @Autowired
    private TestCatalogClient catalogClient;

    @BeforeEach
    void clean() {
        idempotencyRecordRepository.deleteAll();
        outboxEventRepository.deleteAll();
        queueTicketRepository.deleteAll();
        registrationRepository.deleteAll();
        billingClient.reset();
        catalogClient.reset();
    }

    @Test
    void createRegistrationReplaysCompletedResponseWithoutSecondRegistrationOrOutbox() {
        var first = service.create(patientUser(), createRequest(), "reg-create-key-1");
        var replay = service.create(patientUser(), createRequest(), "reg-create-key-1");

        assertThat(replay).isEqualTo(first);
        assertThat(registrationRepository.findAll()).hasSize(1);
        assertThat(outboxEventRepository.findAll()).hasSize(1);
        assertThat(billingClient.createCalls).isEqualTo(1);
    }

    @Test
    void createRegistrationSameKeyDifferentRequestConflicts() {
        service.create(patientUser(), createRequest(), "reg-create-key-2");

        assertThatThrownBy(() -> service.create(patientUser(), new CreateRegistrationRequest(null, 5L, 3L, 1L,
                "全科门诊", 3L, 4L, "王医生", "主任医师", LocalDate.now(), "上午", BigDecimal.valueOf(20)),
                "reg-create-key-2"))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_REPLAY));

        assertThat(registrationRepository.findAll()).hasSize(1);
        assertThat(outboxEventRepository.findAll()).hasSize(1);
    }

    @Test
    void queueCallReplaysCompletedResponseWithoutSecondQueueEvent() {
        QueueTicket ticket = queueTicket(QueueTicketStatus.WAITING);

        var first = service.call(doctorUser(), ticket.getId(), "queue-call-key-1");
        var replay = service.call(doctorUser(), ticket.getId(), "queue-call-key-1");

        assertThat(replay).isEqualTo(first);
        assertThat(queueTicketRepository.findById(ticket.getId()).orElseThrow().getStatus())
                .isEqualTo(QueueTicketStatus.CALLED);
        assertThat(outboxEventRepository.findAll()).hasSize(1);
    }

    @Test
    void createBillFailureRecordsCompensationAndRetryCreatesBill() {
        billingClient.failCreate = true;
        var response = service.create(patientUser(), createRequest(), "reg-create-pending-key");
        Registration pending = registrationRepository.findById(response.id()).orElseThrow();
        assertThat(pending.getStatus()).isEqualTo(RegistrationStatus.WAIT_PAY_BILL_PENDING);
        assertThat(pending.getCompensationStatus()).isEqualTo("PENDING");
        assertThat(pending.getCompensationAction()).isEqualTo("CREATE_CHARGE_BILL");
        assertThat(pending.getCompensationContext()).contains("reg-create-pending-key");

        billingClient.failCreate = false;
        var retried = service.retryCompensation(response.id());

        Registration fixed = registrationRepository.findById(retried.id()).orElseThrow();
        assertThat(fixed.getStatus()).isEqualTo(RegistrationStatus.WAITING_PAYMENT);
        assertThat(fixed.getChargeBillId()).isEqualTo(701L);
        assertThat(fixed.getCompensationStatus()).isNull();
    }

    @Test
    void cancelKeepsOriginalRegistrationWhenBillCancelFailsAndRetryCancelsLater() {
        Registration registration = registration(RegistrationStatus.WAITING_PAYMENT,
                RegistrationPaymentStatus.UNPAID, 701L);
        billingClient.failCancel = true;

        var failedCancel = service.cancel(patientUser(), registration.getId(),
                new CancelRegistrationRequest("patient changed"), "reg-cancel-key-1");

        Registration unchanged = registrationRepository.findById(failedCancel.id()).orElseThrow();
        assertThat(unchanged.getStatus()).isEqualTo(RegistrationStatus.WAITING_PAYMENT);
        assertThat(unchanged.getPaymentStatus()).isEqualTo(RegistrationPaymentStatus.UNPAID);
        assertThat(unchanged.getCompensationStatus()).isEqualTo("PENDING");
        assertThat(unchanged.getCompensationAction()).isEqualTo("CANCEL_UNPAID_CHARGE_BILL");

        billingClient.failCancel = false;
        var retried = service.retryCompensation(registration.getId());

        Registration cancelled = registrationRepository.findById(retried.id()).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(cancelled.getPaymentStatus()).isEqualTo(RegistrationPaymentStatus.CANCELLED);
        assertThat(cancelled.getCompensationStatus()).isNull();
    }

    private CreateRegistrationRequest createRequest() {
        return new CreateRegistrationRequest(null, 5L, 2L, 1L, "全科门诊", 3L, 4L,
                "王医生", "主任医师", LocalDate.now(), "上午", BigDecimal.valueOf(20));
    }

    private QueueTicket queueTicket(QueueTicketStatus status) {
        Registration registration = registration(RegistrationStatus.WAITING, RegistrationPaymentStatus.PAID, 701L);
        QueueTicket ticket = new QueueTicket();
        ticket.setRegistrationId(registration.getId());
        ticket.setPatientId(registration.getPatientId());
        ticket.setDepartmentId(registration.getDepartmentId());
        ticket.setDoctorProfileId(registration.getDoctorProfileId());
        ticket.setAppointmentDate(registration.getAppointmentDate());
        ticket.setQueueNo(1);
        ticket.setStatus(status);
        return queueTicketRepository.saveAndFlush(ticket);
    }

    private Registration registration(RegistrationStatus status, RegistrationPaymentStatus paymentStatus,
            Long chargeBillId) {
        Registration registration = new Registration();
        registration.setRegistrationNo("REGIDEMP" + System.nanoTime());
        registration.setPatientId(7L);
        registration.setScheduleId(2L);
        registration.setDepartmentId(1L);
        registration.setDepartmentName("全科门诊");
        registration.setDoctorProfileId(3L);
        registration.setDoctorStaffId(4L);
        registration.setDoctorName("王医生");
        registration.setDoctorTitle("主任医师");
        registration.setAppointmentDate(LocalDate.now());
        registration.setTimeSlot("上午");
        registration.setRegistrationFee(BigDecimal.valueOf(20));
        registration.setChargeBillId(chargeBillId);
        registration.setStatus(status);
        registration.setPaymentStatus(paymentStatus);
        return registrationRepository.saveAndFlush(registration);
    }

    private CurrentUserInfo patientUser() {
        return new CurrentUserInfo(1L, "PATIENT", Set.of("PATIENT"), 7L, null,
                null, null, "default", 1L, 1L);
    }

    private CurrentUserInfo doctorUser() {
        return new CurrentUserInfo(2L, "DOCTOR", Set.of("DOCTOR"), null,
                4L, 1L, 3L, "default", 1L, 1L);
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
        int reserveCalls;

        TestCatalogClient() {
            super(null, null, null);
        }

        void reset() {
            reserveCalls = 0;
        }

        @Override
        public ReserveCatalogScheduleResult reserveSchedule(Long scheduleId, ReserveCatalogScheduleCommand command,
                String traceId) {
            reserveCalls++;
            return new ReserveCatalogScheduleResult(true, null,
                    new CatalogScheduleSnapshot(scheduleId, 3L, 4L, "王医生", 1L, "全科门诊",
                            LocalDate.now(), "上午", 30, 8, BigDecimal.valueOf(20), "OPEN", 1L));
        }
    }

    static class TestBillingClient extends BillingServiceClient {
        int createCalls;
        boolean failCreate;
        boolean failCancel;

        TestBillingClient() {
            super(null, null, null);
        }

        void reset() {
            createCalls = 0;
            failCreate = false;
            failCancel = false;
        }

        @Override
        public CreateChargeBillResult createRegistrationBill(CreateChargeBillCommand command, String traceId) {
            createCalls++;
            if (failCreate) {
                return new CreateChargeBillResult(null, "BILL_PENDING", false);
            }
            return new CreateChargeBillResult(701L, "UNPAID", true);
        }

        @Override
        public CancelChargeBillResult cancelUnpaidChargeBill(Long chargeBillId, String reason, String traceId) {
            if (failCancel) {
                return new CancelChargeBillResult(chargeBillId, "UNPAID", false);
            }
            return new CancelChargeBillResult(chargeBillId, "CANCELLED", true);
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
