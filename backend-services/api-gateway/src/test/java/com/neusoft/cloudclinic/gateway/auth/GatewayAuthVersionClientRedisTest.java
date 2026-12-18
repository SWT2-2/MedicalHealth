package com.neusoft.cloudclinic.gateway.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.cache.AccountAuthCacheSnapshot;
import com.neusoft.cloudclinic.common.cache.RedisCacheKeys;
import com.neusoft.cloudclinic.common.cache.RedisCacheProperties;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import com.neusoft.cloudclinic.gateway.filter.TraceIdWebFilter;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

class GatewayAuthVersionClientRedisTest {

    private static final String BASE_URL = "http://auth-service:8101";
    private static final long ACCOUNT_ID = 1001L;

    private WebClient.Builder webClientBuilder;
    private WebClient webClient;
    private ExchangeFunction exchangeFunction;
    private ServiceTokenProvider serviceTokenProvider;
    private ReactiveStringRedisTemplate redisTemplate;
    private ReactiveValueOperations<String, String> valueOperations;
    private ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider;
    private ObjectMapper objectMapper;
    private RedisCacheProperties redisCacheProperties;
    private GatewayAuthVersionClient client;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        webClientBuilder = mock(WebClient.Builder.class);
        exchangeFunction = mock(ExchangeFunction.class);
        webClient = WebClient.builder()
                .baseUrl(BASE_URL)
                .exchangeFunction(exchangeFunction)
                .build();
        when(webClientBuilder.baseUrl(BASE_URL)).thenReturn(webClientBuilder);
        when(webClientBuilder.build()).thenReturn(webClient);

        serviceTokenProvider = mock(ServiceTokenProvider.class);

        redisTemplate = mock(ReactiveStringRedisTemplate.class);
        valueOperations = mock(ReactiveValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        redisTemplateProvider = mock(ObjectProvider.class);
        when(redisTemplateProvider.getIfAvailable()).thenReturn(redisTemplate);

        objectMapper = new ObjectMapper();
        redisCacheProperties = new RedisCacheProperties();
        redisCacheProperties.setEnabled(true);

        client = new GatewayAuthVersionClient(webClientBuilder, serviceTokenProvider, BASE_URL,
                redisTemplateProvider, objectMapper, redisCacheProperties);
    }

    @Test
    void cacheHitWithActiveSnapshotPassesWithoutCallingHttp() throws Exception {
        stubCachedSnapshot(snapshot("ACTIVE", Set.of("DOCTOR"), "default", 5L, 3L));

        client.validate(claims("DOCTOR", "default", 5L, 3L), "trace-hit").block();

        verify(valueOperations).get(RedisCacheKeys.authAccountVersion(ACCOUNT_ID));
        assertNoHttpFallback();
    }

    @Test
    void cacheHitWithDisabledAccountThrowsStateConflictWithoutCallingHttp() throws Exception {
        assertRejected(snapshot("DISABLED", Set.of("DOCTOR"), "default", 5L, 3L),
                claims("DOCTOR", "default", 5L, 3L), ErrorCode.STATE_CONFLICT);
    }

    @Test
    void cacheHitWithLockedAccountThrowsStateConflictWithoutCallingHttp() throws Exception {
        assertRejected(snapshot("LOCKED", Set.of("DOCTOR"), "default", 5L, 3L),
                claims("DOCTOR", "default", 5L, 3L), ErrorCode.STATE_CONFLICT);
    }

    @Test
    void cacheHitWithRoleMismatchThrowsAuthRequiredWithoutCallingHttp() throws Exception {
        assertRejected(snapshot("ACTIVE", Set.of("DOCTOR"), "default", 5L, 3L),
                claims("ADMIN", "default", 5L, 3L), ErrorCode.AUTH_REQUIRED);
    }

    @Test
    void cacheHitWithTenantMismatchThrowsAuthRequiredWithoutCallingHttp() throws Exception {
        assertRejected(snapshot("ACTIVE", Set.of("DOCTOR"), "default", 5L, 3L),
                claims("DOCTOR", "other-tenant", 5L, 3L), ErrorCode.AUTH_REQUIRED);
    }

    @Test
    void cacheHitWithStaleTokenVersionThrowsTokenRevokedWithoutCallingHttp() throws Exception {
        assertRejected(snapshot("ACTIVE", Set.of("DOCTOR"), "default", 5L, 3L),
                claims("DOCTOR", "default", 4L, 3L), ErrorCode.TOKEN_REVOKED);
    }

    @Test
    void cacheHitWithStalePermissionsVersionThrowsPermissionVersionExpiredWithoutCallingHttp()
            throws Exception {
        assertRejected(snapshot("ACTIVE", Set.of("DOCTOR"), "default", 5L, 3L),
                claims("DOCTOR", "default", 5L, 2L), ErrorCode.PERMISSION_VERSION_EXPIRED);
    }

    @Test
    void cacheMissFallsBackToHttpAndPasses() {
        when(valueOperations.get(RedisCacheKeys.authAccountVersion(ACCOUNT_ID)))
                .thenReturn(Mono.empty());

        validateAndAssertHttpFallback(claims("DOCTOR", "default", 5L, 3L));
    }

    @Test
    void corruptedJsonFallsBackToHttpAndPasses() {
        when(valueOperations.get(RedisCacheKeys.authAccountVersion(ACCOUNT_ID)))
                .thenReturn(Mono.just("{not-valid-json"));

        validateAndAssertHttpFallback(claims("DOCTOR", "default", 5L, 3L));
    }

    @Test
    void blankPayloadFallsBackToHttpAndPasses() {
        when(valueOperations.get(RedisCacheKeys.authAccountVersion(ACCOUNT_ID)))
                .thenReturn(Mono.just("   "));

        validateAndAssertHttpFallback(claims("DOCTOR", "default", 5L, 3L));
    }

    @Test
    void redisErrorFallsBackToHttpAndPasses() {
        when(valueOperations.get(RedisCacheKeys.authAccountVersion(ACCOUNT_ID)))
                .thenReturn(Mono.error(new IllegalStateException("redis unavailable")));

        validateAndAssertHttpFallback(claims("DOCTOR", "default", 5L, 3L));
    }

    @Test
    void redisTimeoutFallsBackToHttpAndPasses() {
        when(valueOperations.get(RedisCacheKeys.authAccountVersion(ACCOUNT_ID)))
                .thenReturn(Mono.never());

        validateAndAssertHttpFallback(claims("DOCTOR", "default", 5L, 3L));
    }

    @Test
    void disabledRedisCacheFallsBackToHttpWithoutReadingRedis() {
        redisCacheProperties.setEnabled(false);

        validateAndAssertHttpFallback(claims("DOCTOR", "default", 5L, 3L));
        verify(redisTemplate, never()).opsForValue();
    }

    @Test
    void unavailableRedisTemplateFallsBackToHttpWithoutReadingRedis() {
        when(redisTemplateProvider.getIfAvailable()).thenReturn(null);

        validateAndAssertHttpFallback(claims("DOCTOR", "default", 5L, 3L));
        verify(redisTemplate, never()).opsForValue();
    }

    private void assertRejected(AccountAuthCacheSnapshot snapshot, GatewayJwtClaims claims,
            ErrorCode expectedCode) throws Exception {
        stubCachedSnapshot(snapshot);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> client.validate(claims, "trace-reject").block());

        assertEquals(expectedCode, exception.getErrorCode());
        assertNoHttpFallback();
    }

    private void validateAndAssertHttpFallback(GatewayJwtClaims claims) {
        stubHttpSuccess();

        client.validate(claims, "trace-fallback").block();

        ArgumentCaptor<ClientRequest> requestCaptor = ArgumentCaptor.forClass(ClientRequest.class);
        verify(exchangeFunction).exchange(requestCaptor.capture());
        ClientRequest request = requestCaptor.getValue();
        assertEquals(HttpMethod.POST, request.method());
        assertEquals("/api/internal/auth/token-version/validate", request.url().getPath());
        assertEquals("Bearer service-token", request.headers().getFirst(HttpHeaders.AUTHORIZATION));
        assertEquals("trace-fallback", request.headers().getFirst(TraceIdWebFilter.TRACE_ID_HEADER));
        verify(serviceTokenProvider).generateToken("api-gateway", "auth-service",
                "auth.token-version.validate", "trace-fallback", "default");
    }

    private void assertNoHttpFallback() {
        verifyNoInteractions(exchangeFunction);
        verify(serviceTokenProvider, never()).generateToken(any(), any(), any(), any(), any());
    }

    private void stubHttpSuccess() {
        when(serviceTokenProvider.generateToken(anyString(), anyString(), anyString(), anyString(),
                anyString())).thenReturn("service-token");
        when(exchangeFunction.exchange(any(ClientRequest.class))).thenReturn(Mono.just(
                ClientResponse.create(HttpStatus.OK)
                        .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .body("{\"code\":\"SUCCESS\"}")
                        .build()));
    }

    private void stubCachedSnapshot(AccountAuthCacheSnapshot snapshot) throws Exception {
        when(valueOperations.get(RedisCacheKeys.authAccountVersion(ACCOUNT_ID)))
                .thenReturn(Mono.just(objectMapper.writeValueAsString(snapshot)));
    }

    private AccountAuthCacheSnapshot snapshot(String accountStatus, Set<String> roles, String tenant,
            long tokenVersion, long permissionsVersion) {
        return new AccountAuthCacheSnapshot(ACCOUNT_ID, accountStatus, tenant, roles, tokenVersion,
                permissionsVersion);
    }

    private GatewayJwtClaims claims(String activeRole, String tenant, long tokenVersion,
            long permissionsVersion) {
        return new GatewayJwtClaims(ACCOUNT_ID, activeRole, Set.of(activeRole), null, null, null,
                null, tenant, permissionsVersion, tokenVersion, Instant.now().plusSeconds(60));
    }
}
