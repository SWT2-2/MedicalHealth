package com.neusoft.cloudclinic.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.config.GatewayProperties;
import org.springframework.cloud.gateway.handler.predicate.PredicateDefinition;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionLocator;
import org.springframework.core.env.Environment;
import reactor.test.StepVerifier;

@SpringBootTest(classes = ApiGatewayApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RouteConfigurationTest {

    private static final Map<String, ExpectedRoute> EXPECTED_REST_ROUTES = new LinkedHashMap<>();

    static {
        EXPECTED_REST_ROUTES.put("auth-service",
                new ExpectedRoute("http://auth-service:8101", List.of("/api/auth/**")));
        EXPECTED_REST_ROUTES.put("catalog-service",
                new ExpectedRoute("http://catalog-service:8102", List.of("/api/catalog/**", "/api/doctor/**")));
        EXPECTED_REST_ROUTES.put("ai-business-streams",
                new ExpectedRoute("http://ai-service:8112", List.of(
                        "/api/triage/consult/stream",
                        "/api/outpatient/ai-suggestions/stream",
                        "/api/prescription/check/stream",
                        "/api/medical-record/generate/stream",
                        "/api/medical-tech/ai-preliminary-reports/stream")));
        EXPECTED_REST_ROUTES.put("patient-service",
                new ExpectedRoute("http://patient-service:8103", List.of("/api/patient/**", "/api/triage/**")));
        EXPECTED_REST_ROUTES.put("registration-service",
                new ExpectedRoute("http://registration-service:8104", List.of("/api/registrations/**", "/api/registration/**")));
        EXPECTED_REST_ROUTES.put("outpatient-service",
                new ExpectedRoute("http://outpatient-service:8105", List.of("/api/outpatient/**")));
        EXPECTED_REST_ROUTES.put("medical-tech-service",
                new ExpectedRoute("http://medical-tech-service:8106", List.of("/api/medical-tech/**")));
        EXPECTED_REST_ROUTES.put("treatment-service",
                new ExpectedRoute("http://treatment-service:8107", List.of("/api/treatment/**")));
        EXPECTED_REST_ROUTES.put("prescription-service",
                new ExpectedRoute("http://prescription-service:8108", List.of("/api/prescriptions/**", "/api/prescription/**")));
        EXPECTED_REST_ROUTES.put("billing-service",
                new ExpectedRoute("http://billing-service:8109", List.of("/api/billing/**")));
        EXPECTED_REST_ROUTES.put("pharmacy-service",
                new ExpectedRoute("http://pharmacy-service:8110", List.of("/api/pharmacy/**")));
        EXPECTED_REST_ROUTES.put("medical-record-service",
                new ExpectedRoute("http://medical-record-service:8111",
                        List.of("/api/medical-records/**", "/api/medical-record/**", "/api/case-archives/**")));
        EXPECTED_REST_ROUTES.put("ai-service",
                new ExpectedRoute("http://ai-service:8112", List.of("/api/ai/**")));
        EXPECTED_REST_ROUTES.put("notification-service",
                new ExpectedRoute("http://notification-service:8113", List.of("/api/notifications/**")));
        EXPECTED_REST_ROUTES.put("ops-service",
                new ExpectedRoute("http://ops-service:8114", List.of("/api/ops/**")));
    }

    @Autowired
    private GatewayProperties gatewayProperties;

    @Autowired
    private RouteDefinitionLocator routeDefinitionLocator;

    @Autowired
    private Environment environment;

    @Test
    @DisplayName("Gateway Server WebFlux 配置绑定为实际 RouteDefinition")
    void routesBindToGatewayPropertiesAndLocator() {
        assertThat(GatewayProperties.PREFIX).isEqualTo("spring.cloud.gateway.server.webflux");
        assertThat(environment.getProperty("spring.cloud.gateway.routes[0].id")).isNull();
        assertThat(environment.getProperty(GatewayProperties.PREFIX + ".routes[0].id")).isEqualTo("auth-service");

        Map<String, RouteDefinition> propertyRoutes = byId(gatewayProperties.getRoutes());
        assertThat(propertyRoutes.keySet()).containsAll(EXPECTED_REST_ROUTES.keySet());
        EXPECTED_REST_ROUTES.forEach((id, expected) -> assertRoute(propertyRoutes.get(id), expected));

        RouteDefinition websocketRoute = propertyRoutes.get("notification-websocket");
        assertThat(websocketRoute.getUri()).isEqualTo(URI.create("ws://notification-service:8113/ws/notifications"));
        assertPathPredicate(websocketRoute, List.of("/ws/notifications"));

        StepVerifier.create(routeDefinitionLocator.getRouteDefinitions().collectList())
                .assertNext(routes -> assertThat(byId(routes).keySet())
                        .containsAll(propertyRoutes.keySet()))
                .verifyComplete();
    }

    private void assertRoute(RouteDefinition route, ExpectedRoute expected) {
        assertThat(route).isNotNull();
        assertThat(route.getUri()).isEqualTo(URI.create(expected.uri()));
        assertPathPredicate(route, expected.paths());
    }

    private void assertPathPredicate(RouteDefinition route, List<String> paths) {
        PredicateDefinition pathPredicate = route.getPredicates()
                .stream()
                .filter(predicate -> "Path".equals(predicate.getName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing Path predicate for " + route.getId()));
        String pathArguments = String.join(",", pathPredicate.getArgs().values());
        assertThat(pathArguments).contains(paths.toArray(String[]::new));
    }

    private Map<String, RouteDefinition> byId(Collection<RouteDefinition> routes) {
        return routes.stream().collect(Collectors.toMap(
                RouteDefinition::getId,
                Function.identity(),
                (left, right) -> left,
                LinkedHashMap::new));
    }

    private record ExpectedRoute(String uri, List<String> paths) {
    }
}
