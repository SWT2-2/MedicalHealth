package com.neusoft.cloudclinic.registration.infrastructure.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.config.JacksonConfig;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProperties;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.registration.dto.ReserveCatalogScheduleCommand;
import io.jsonwebtoken.Claims;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class CatalogServiceClientTest {

    private final ServiceTokenProvider provider = new ServiceTokenProvider(properties());

    @Test
    void reserveScheduleSendsServiceTokenTraceIdempotencyAndBody() {
        RestClient.Builder builder = restClientBuilder("http://catalog-service:8102");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        CatalogServiceClient client = new CatalogServiceClient(builder.build(), provider, objectMapper());

        server.expect(once(), requestTo("http://catalog-service:8102/api/internal/catalog/schedules/2/reserve"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(SecurityConstants.X_TRACE_ID, "trace-18"))
                .andExpect(header("Idempotency-Key", "registration-schedule:7:2"))
                .andExpect(request -> assertServiceToken(request.getHeaders()))
                .andExpect(jsonPath("$.patientId").value(7))
                .andExpect(jsonPath("$.registrationId").doesNotExist())
                .andExpect(jsonPath("$.tenant").value("default"))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"reserved":true,"schedule":{"scheduleId":2,"doctorProfileId":31,"staffId":41,"doctorName":"真实医生","departmentId":11,"departmentName":"真实内科","scheduleDate":"2026-06-19","timeSlot":"MORNING","totalQuota":30,"remainingQuota":8,"registrationFee":35.00,"status":"OPEN","version":6},"department":{"departmentId":11,"name":"真实内科"},"doctor":{"doctorProfileId":31,"name":"真实医生"}}}
                        """, MediaType.APPLICATION_JSON));

        var response = client.reserveSchedule(2L,
                new ReserveCatalogScheduleCommand(7L, null, "default"), "trace-18");

        assertThat(response.reserved()).isTrue();
        assertThat(response.schedule().departmentName()).isEqualTo("真实内科");
        assertThat(response.schedule().registrationFee()).isEqualByComparingTo("35.00");
        server.verify();
    }

    private void assertServiceToken(HttpHeaders headers) throws IOException {
        String auth = headers.getFirst(SecurityConstants.AUTHORIZATION_HEADER);
        assertThat(auth).startsWith(SecurityConstants.BEARER_PREFIX);
        Claims claims = provider.parseAndValidate(
                auth.substring(SecurityConstants.BEARER_PREFIX.length()), "catalog-service").getPayload();
        assertThat(claims.getSubject()).isEqualTo("registration-service");
        assertThat(claims.get("scope", String.class)).isEqualTo("catalog.schedule.reserve");
        assertThat(claims.get("traceId", String.class)).isEqualTo("trace-18");
        assertThat(claims.get("tenant", String.class)).isEqualTo("default");
    }

    private ServiceTokenProperties properties() {
        ServiceTokenProperties properties = new ServiceTokenProperties();
        properties.setSecret("cloudclinic-service-token-secret-must-be-at-least-32-bytes");
        return properties;
    }

    private ObjectMapper objectMapper() {
        return new JacksonConfig().objectMapper();
    }

    private RestClient.Builder restClientBuilder(String baseUrl) {
        ObjectMapper objectMapper = objectMapper();
        return RestClient.builder()
                .baseUrl(baseUrl)
                .messageConverters(converters -> {
                    converters.removeIf(MappingJackson2HttpMessageConverter.class::isInstance);
                    converters.add(new MappingJackson2HttpMessageConverter(objectMapper));
                });
    }
}
