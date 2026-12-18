package com.neusoft.cloudclinic.prescription.infrastructure.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.neusoft.cloudclinic.common.security.InternalActorEnvelope;
import com.neusoft.cloudclinic.common.security.ServiceTokenProperties;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Verifies that ordinary prescription review propagates the real trusted actor envelope and trace
 * id as headers, which the ai-service review enricher needs to read the patient allergy history with
 * the caller's real identity.
 */
class RestAiSceneClientActorHeaderTest {

    private static final String TRACE_ID = "trace-prescription-ai-actor-1";

    @Test
    void invokePropagatesActorHeadersTraceIdAndServiceToken() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ai-service.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        ServiceTokenProperties properties = new ServiceTokenProperties();
        properties.setSecret("prescription-ai-actor-test-secret-0123456789abcdef");
        RestAiSceneClient client = new RestAiSceneClient(builder.build(),
                new ServiceTokenProvider(properties));
        InternalActorEnvelope actor = new InternalActorEnvelope(20L, "DOCTOR", 77L, null, 100L, 77L,
                "default");

        server.expect(requestTo("http://ai-service.test/api/internal/ai/scenes/invoke"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> {
                    assertThat(request.getHeaders().getFirst("Authorization")).startsWith("Bearer ");
                    assertThat(request.getHeaders().getFirst("X-Trace-Id")).isEqualTo(TRACE_ID);
                    assertThat(request.getHeaders().getFirst("X-Actor-Account-Id")).isEqualTo("20");
                    assertThat(request.getHeaders().getFirst("X-Actor-Role")).isEqualTo("DOCTOR");
                    assertThat(request.getHeaders().getFirst("X-Actor-Staff-Id")).isEqualTo("77");
                    assertThat(request.getHeaders().getFirst("X-Actor-Target-Patient-Id")).isEqualTo("100");
                    assertThat(request.getHeaders().getFirst("X-Actor-Target-Doctor-Staff-Id")).isEqualTo("77");
                    assertThat(request.getHeaders().getFirst("X-Actor-Tenant-Id")).isEqualTo("default");
                    assertThat(request.getHeaders().getFirst("Idempotency-Key"))
                            .contains("prescription-ai:PRESCRIPTION_REVIEW:1500:" + TRACE_ID);
                })
                .andExpect(content().json("""
                        {"scenario":"PRESCRIPTION_REVIEW","businessType":"PRESCRIPTION",
                         "businessId":"1500","patientId":100,"operatorStaffId":77,
                         "input":{"prescription":{"prescriptionId":1500}}}
                        """, false))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"aiRecordId":9001,"aiRecordNo":"AIR2026121800001",
                         "scenario":"PRESCRIPTION_REVIEW","status":"SUCCEEDED","mode":"SPRING_AI",
                         "promptVersion":"prescription-review-v1","ragHit":false,
                         "result":{"riskLevel":"CRITICAL","compatibilityEvidences":[]},
                         "warnings":[],"metadata":{}}}
                        """, MediaType.APPLICATION_JSON));

        AiSceneClient.AiSceneInvokeResponse response = client.invoke("PRESCRIPTION_REVIEW", "PRESCRIPTION",
                "1500", 100L, 77L, Map.of("prescription", Map.of("prescriptionId", 1500)), actor, TRACE_ID);

        assertThat(response.aiRecordId()).isEqualTo(9001L);
        assertThat(response.aiRecordNo()).isEqualTo("AIR2026121800001");
        assertThat(response.result()).containsEntry("riskLevel", "CRITICAL");
        server.verify();
        System.out.println("prescription-ai actor propagation: httpStatus=200, aiRecordId="
                + response.aiRecordId() + ", aiRecordNo=" + response.aiRecordNo()
                + ", X-Actor-Role=DOCTOR, X-Actor-Target-Patient-Id=100, X-Trace-Id=" + TRACE_ID);
    }
}
