package com.neusoft.cloudclinic.gateway.openapi;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.Result;
import io.swagger.v3.oas.models.OpenAPI;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

@RestController
@ConditionalOnProperty(prefix = "cloudclinic.openapi", name = "enabled", havingValue = "true")
public class OpenApiAggregationController {

    private final OpenApiAggregationProperties properties;
    private final WebClient webClient;
    private final ObjectMapper objectMapper;
    private final OpenAPI openAPI;

    public OpenApiAggregationController(OpenApiAggregationProperties properties, WebClient.Builder webClientBuilder,
            ObjectMapper objectMapper, OpenAPI openAPI) {
        this.properties = properties;
        this.webClient = webClientBuilder.build();
        this.objectMapper = objectMapper;
        this.openAPI = openAPI;
    }

    @GetMapping("/v3/api-docs/swagger-config")
    public Mono<Map<String, Object>> swaggerConfig() {
        List<Map<String, String>> urls = properties.getServices()
                .stream()
                .sorted(Comparator.comparing(OpenApiAggregationProperties.ServiceDoc::getName))
                .map(service -> Map.of(
                        "name", displayName(service),
                        "url", "/v3/api-docs/" + service.getName()))
                .toList();
        return Mono.just(Map.of("urls", urls));
    }

    @GetMapping(value = "/v3/api-docs", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<String>> gatewayApiDocs() {
        try {
            return Mono.just(ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(objectMapper.writeValueAsString(openAPI)));
        } catch (JsonProcessingException ex) {
            return Mono.just(errorResponse(ErrorCode.INTERNAL_ERROR));
        }
    }

    @GetMapping(value = "/v3/api-docs/{service}", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<String>> serviceApiDocs(@PathVariable String service) {
        Optional<OpenApiAggregationProperties.ServiceDoc> serviceDoc = properties.getServices()
                .stream()
                .filter(doc -> service.equals(doc.getName()))
                .findFirst();
        if (serviceDoc.isEmpty()) {
            return Mono.just(errorResponse(ErrorCode.NOT_FOUND));
        }
        return webClient.get()
                .uri(serviceDoc.get().getUrl())
                .retrieve()
                .bodyToMono(String.class)
                .map(body -> ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(body))
                .onErrorReturn(errorResponse(ErrorCode.DOWNSTREAM_UNAVAILABLE));
    }

    private String displayName(OpenApiAggregationProperties.ServiceDoc service) {
        return service.getDisplayName() == null || service.getDisplayName().isBlank()
                ? service.getName()
                : service.getDisplayName();
    }

    private ResponseEntity<String> errorResponse(ErrorCode errorCode) {
        try {
            return ResponseEntity.status(errorCode.httpStatus())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(objectMapper.writeValueAsString(Result.failure(errorCode)));
        } catch (JsonProcessingException ex) {
            return ResponseEntity.status(errorCode.httpStatus()).body("{\"code\":\"" + errorCode.code() + "\"}");
        }
    }
}
