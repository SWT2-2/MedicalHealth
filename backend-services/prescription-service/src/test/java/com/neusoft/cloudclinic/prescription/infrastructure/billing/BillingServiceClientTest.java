package com.neusoft.cloudclinic.prescription.infrastructure.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.config.JacksonConfig;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProperties;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.prescription.dto.CreateChargeBillCommand;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class BillingServiceClientTest {

    @Test
    void cancelUnpaidChargeBillCallsInternalBillingWithServiceTokenTraceAndIdempotencyKey() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://billing-service:8109");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        ObjectMapper objectMapper = new JacksonConfig().objectMapper();
        BillingServiceClient client = new BillingServiceClient(builder.build(), provider(), objectMapper);

        server.expect(once(), requestTo(
                        "http://billing-service:8109/api/internal/billing/charge-bills/71001/cancel-unpaid"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(SecurityConstants.X_TRACE_ID, "trace-withdraw"))
                .andExpect(header("Idempotency-Key", "withdraw-key-1"))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"chargeBillId":71001,"status":"CANCELLED","cancelled":true}}
                        """, MediaType.APPLICATION_JSON));

        var result = client.cancelUnpaidChargeBill(71001L, "患者暂不取药", "trace-withdraw",
                "withdraw-key-1");

        assertThat(result.chargeBillId()).isEqualTo(71001L);
        assertThat(result.status()).isEqualTo("CANCELLED");
        assertThat(result.cancelled()).isTrue();
        server.verify();
    }

    @Test
    void createPrescriptionBillCallsInternalBillingWithServiceTokenTraceAndIdempotencyKey() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://billing-service:8109");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        ObjectMapper objectMapper = new JacksonConfig().objectMapper();
        BillingServiceClient client = new BillingServiceClient(builder.build(), provider(), objectMapper);

        server.expect(once(), requestTo("http://billing-service:8109/api/internal/billing/charge-bills"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(SecurityConstants.X_TRACE_ID, "trace-confirm"))
                .andExpect(header("Idempotency-Key", "prescription:101"))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"chargeBillId":71021,"status":"UNPAID","created":true}}
                        """, MediaType.APPLICATION_JSON));

        var result = client.createPrescriptionBill(new CreateChargeBillCommand("PRESCRIPTION", 101L, 1001L,
                new BigDecimal("28.00"), "处方费用", null, 80001L, 70001L, null,
                301L, null, 21L, null, "prescription:101"), "trace-confirm");

        assertThat(result.chargeBillId()).isEqualTo(71021L);
        assertThat(result.status()).isEqualTo("UNPAID");
        assertThat(result.created()).isTrue();
        server.verify();
    }

    private ServiceTokenProvider provider() {
        ServiceTokenProperties properties = new ServiceTokenProperties();
        properties.setSecret("cloudclinic-service-token-secret-must-be-at-least-32-bytes");
        return new ServiceTokenProvider(properties);
    }
}
