package com.neusoft.cloudclinic.prescription.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.config.JacksonConfig;
import com.neusoft.cloudclinic.common.domain.OutboxEvent;
import com.neusoft.cloudclinic.common.domain.OutboxStatus;
import com.neusoft.cloudclinic.common.repository.OutboxEventRepository;
import com.neusoft.cloudclinic.prescription.dto.ApplyPharmacyPrescriptionPaidCommand;
import com.neusoft.cloudclinic.prescription.infrastructure.pharmacy.PharmacyServiceClient;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PrescriptionOutboxDispatcherTest {

    private final OutboxEventRepository outboxEventRepository = mock(OutboxEventRepository.class);
    private final PharmacyServiceClient pharmacyServiceClient = mock(PharmacyServiceClient.class);
    private final ObjectMapper objectMapper = new JacksonConfig().objectMapper();
    private final PrescriptionOutboxDispatcher dispatcher = new PrescriptionOutboxDispatcher(
            outboxEventRepository, objectMapper, pharmacyServiceClient);

    @Test
    void dispatchPrescriptionPaidUsesPharmacyRequestContract() {
        OutboxEvent event = new OutboxEvent();
        event.setEventId("event-rx-paid");
        event.setEventType("PrescriptionPaidEvent");
        event.setAggregateId("101");
        event.setPayloadJson("""
                {"eventId":"event-rx-paid","payload":{"prescriptionId":101,"prescriptionNo":"RX101",
                "visitCaseId":201,"registrationId":301,"patientId":401,"doctorStaffId":501,
                "departmentId":601,"chargeBillId":701,"paymentRecordId":801,"paidAmount":12.00,
                "paidAt":"2026-06-19T18:35:16","traceId":"trace-rx",
                "items":[{"id":901,"drugId":1001,"drugName":"Ibuprofen Tablet","dosage":"0.2g",
                "usageMethod":"oral","frequency":"three times daily","durationDays":3,"quantity":1,
                "unitPrice":12.00,"amount":12.00,"remarks":"use when fever occurs"}]}}
                """);
        when(outboxEventRepository.findByStatus(OutboxStatus.NEW)).thenReturn(List.of(event));

        int published = dispatcher.dispatchNewEvents();

        assertThat(published).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        ArgumentCaptor<ApplyPharmacyPrescriptionPaidCommand> captor =
                ArgumentCaptor.forClass(ApplyPharmacyPrescriptionPaidCommand.class);
        verify(pharmacyServiceClient).applyPrescriptionPaid(captor.capture());
        ApplyPharmacyPrescriptionPaidCommand command = captor.getValue();
        assertThat(command.traceId()).isEqualTo("trace-rx");
        assertThat(command.items()).hasSize(1);
        assertThat(command.items().get(0).drugId()).isEqualTo(1001L);
        assertThat(command.items().get(0).drugName()).isEqualTo("Ibuprofen Tablet");
    }
}
