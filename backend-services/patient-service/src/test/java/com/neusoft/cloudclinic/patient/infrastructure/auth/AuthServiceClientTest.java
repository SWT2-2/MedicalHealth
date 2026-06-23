package com.neusoft.cloudclinic.patient.infrastructure.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;

class AuthServiceClientTest {

    private final ServiceTokenProvider serviceTokenProvider = mock(ServiceTokenProvider.class);
    private MockRestServiceServer server;
    private AuthServiceClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://auth-service:8101");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new AuthServiceClient(builder.build(), serviceTokenProvider, new ObjectMapper());
    }

    @Test
    void loginPatientSendsCorrectRequestBody() {
        expectSuccess("trace-123");

        client.loginPatient(new AuthServiceClient.AuthLoginRequest("patient_user", "pass", 100L), "trace-123");

        server.verify();
    }

    @Test
    void loginPatientCallsCorrectUrl() {
        expectSuccess("trace-123");
        client.loginPatient(new AuthServiceClient.AuthLoginRequest("patient_user", "pass", 100L), "trace-123");
        server.verify();
    }

    @Test
    void loginPatientIncludesServiceTokenHeader() {
        expectSuccess("trace-123");
        client.loginPatient(new AuthServiceClient.AuthLoginRequest("patient_user", "pass", 100L), "trace-123");
        server.verify();
    }

    @Test
    void loginPatientIncludesTraceIdHeader() {
        expectSuccess("trace-123");
        client.loginPatient(new AuthServiceClient.AuthLoginRequest("patient_user", "pass", 100L), "trace-123");
        server.verify();
    }

    @Test
    void loginPatientServiceTokenAuthFailureMapsToServiceAuthRequired() {
        expectError(UNAUTHORIZED, "{\"code\":\"SERVICE_AUTH_REQUIRED\"}");
        assertBusinessError(() -> client.loginPatient(request(), "trace-123"), ErrorCode.SERVICE_AUTH_REQUIRED);
    }

    @Test
    void loginPatientUserAuthFailureMapsToAuthRequired() {
        expectError(UNAUTHORIZED, "{\"code\":\"AUTH_REQUIRED\"}");
        assertBusinessError(() -> client.loginPatient(request(), "trace-123"), ErrorCode.AUTH_REQUIRED);
    }

    @Test
    void loginPatientStateConflictMapsToStateConflict() {
        expectError(UNAUTHORIZED, "{\"code\":\"STATE_CONFLICT\"}");
        assertBusinessError(() -> client.loginPatient(request(), "trace-123"), ErrorCode.STATE_CONFLICT);
    }

    @Test
    void loginPatient5xxMapsToDownstreamUnavailable() {
        when(serviceTokenProvider.generateToken("patient-service", "auth-service",
                "auth.patient.login", "trace-123", null)).thenReturn("svc-token");
        server.expect(once(), requestTo("http://auth-service:8101/api/auth/internal/patient/login"))
                .andRespond(withServerError());
        assertBusinessError(() -> client.loginPatient(request(), "trace-123"), ErrorCode.DOWNSTREAM_UNAVAILABLE);
    }

    @Test
    void loginPatientNetworkErrorMapsToDownstreamUnavailable() {
        RestClient failingRestClient = mock(RestClient.class);
        AuthServiceClient failingClient = new AuthServiceClient(failingRestClient, serviceTokenProvider, new ObjectMapper());
        when(serviceTokenProvider.generateToken("patient-service", "auth-service",
                "auth.patient.login", "trace-123", null)).thenReturn("svc-token");
        when(failingRestClient.post()).thenThrow(new org.springframework.web.client.RestClientException("connection refused"));

        assertBusinessError(() -> failingClient.loginPatient(request(), "trace-123"), ErrorCode.DOWNSTREAM_UNAVAILABLE);
    }

    @Test
    void loginPatientReturnsExactlyParsedAuthResponse() {
        when(serviceTokenProvider.generateToken("patient-service", "auth-service",
                "auth.patient.login", "trace-123", null)).thenReturn("svc-token");
        server.expect(once(), requestTo("http://auth-service:8101/api/auth/internal/patient/login"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"accessToken":"access-x","refreshToken":"refresh-y","tokenType":"Bearer","expiresIn":3600,"activeRole":"PATIENT","roles":["PATIENT"],"permissionsVersion":3,"tokenVersion":5}}
                        """, MediaType.APPLICATION_JSON));

        AuthServiceClient.AuthLoginResponse response = client.loginPatient(request(), "trace-123");

        assertThat(response.accessToken()).isEqualTo("access-x");
        assertThat(response.refreshToken()).isEqualTo("refresh-y");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(3600);
        assertThat(response.activeRole()).isEqualTo("PATIENT");
        assertThat(response.roles()).isEqualTo(Set.of("PATIENT"));
        assertThat(response.permissionsVersion()).isEqualTo(3);
        assertThat(response.tokenVersion()).isEqualTo(5);
    }

    @Test
    void createPatientAccountSendsServiceTokenAndRequestBody() {
        when(serviceTokenProvider.generateToken("patient-service", "auth-service",
                "auth.patient.account.create", "trace-123", null)).thenReturn("svc-token");
        server.expect(once(), requestTo("http://auth-service:8101/api/auth/internal/patient/accounts"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(SecurityConstants.AUTHORIZATION_HEADER, "Bearer svc-token"))
                .andExpect(header(SecurityConstants.X_TRACE_ID, "trace-123"))
                .andExpect(jsonPath("$.authUsername").value("13900000001"))
                .andExpect(jsonPath("$.password").value("password"))
                .andExpect(jsonPath("$.patientId").value(100))
                .andExpect(jsonPath("$.tenant").value("default"))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"accountId":200001,"authUsername":"13900000001","patientId":100,"activeRole":"PATIENT","tenant":"default"}}
                        """, MediaType.APPLICATION_JSON));

        AuthServiceClient.AuthPatientAccountResponse response = client.createPatientAccount(
                new AuthServiceClient.AuthPatientAccountRequest("13900000001", "password", 100L, "default"),
                "trace-123");

        assertThat(response.accountId()).isEqualTo(200001L);
        assertThat(response.authUsername()).isEqualTo("13900000001");
        assertThat(response.activeRole()).isEqualTo("PATIENT");
    }

    @Test
    void createPatientAccountConflictMapsToStateConflict() {
        when(serviceTokenProvider.generateToken("patient-service", "auth-service",
                "auth.patient.account.create", "trace-123", null)).thenReturn("svc-token");
        server.expect(once(), requestTo("http://auth-service:8101/api/auth/internal/patient/accounts"))
                .andRespond(withStatus(org.springframework.http.HttpStatus.CONFLICT)
                        .body("{\"code\":\"STATE_CONFLICT\"}")
                        .contentType(MediaType.APPLICATION_JSON));

        assertBusinessError(() -> client.createPatientAccount(
                new AuthServiceClient.AuthPatientAccountRequest("13900000001", "password", 100L, "default"),
                "trace-123"), ErrorCode.STATE_CONFLICT);
    }

    private void expectSuccess(String traceId) {
        when(serviceTokenProvider.generateToken("patient-service", "auth-service",
                "auth.patient.login", traceId, null)).thenReturn("svc-token");
        server.expect(once(), requestTo("http://auth-service:8101/api/auth/internal/patient/login"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(SecurityConstants.AUTHORIZATION_HEADER, "Bearer svc-token"))
                .andExpect(header(SecurityConstants.X_TRACE_ID, traceId))
                .andExpect(jsonPath("$.authUsername").value("patient_user"))
                .andExpect(jsonPath("$.password").value("pass"))
                .andExpect(jsonPath("$.patientId").value(100))
                .andRespond(withSuccess("""
                        {"code":"SUCCESS","data":{"accessToken":"access","refreshToken":"refresh","tokenType":"Bearer","expiresIn":3600,"activeRole":"PATIENT","roles":["PATIENT"],"permissionsVersion":0,"tokenVersion":0}}
                        """, MediaType.APPLICATION_JSON));
    }

    private void expectError(org.springframework.http.HttpStatusCode status, String body) {
        when(serviceTokenProvider.generateToken("patient-service", "auth-service",
                "auth.patient.login", "trace-123", null)).thenReturn("svc-token");
        server.expect(once(), requestTo("http://auth-service:8101/api/auth/internal/patient/login"))
                .andRespond(withStatus(status).body(body).contentType(MediaType.APPLICATION_JSON));
    }

    private AuthServiceClient.AuthLoginRequest request() {
        return new AuthServiceClient.AuthLoginRequest("patient_user", "pass", 100L);
    }

    private void assertBusinessError(ThrowingCall call, ErrorCode errorCode) {
        assertThatThrownBy(call::invoke)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(errorCode);
    }

    @FunctionalInterface
    private interface ThrowingCall {
        void invoke();
    }
}
