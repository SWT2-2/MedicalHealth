package com.neusoft.cloudclinic.ai.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import io.modelcontextprotocol.server.McpSyncServer;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;

/**
 * Phase 3 acceptance test for the MCP server's default-off contract.
 *
 * <p>The production {@code application.yml} ships {@code spring.ai.mcp.server.enabled=false}; this
 * test deliberately does not override it, so it proves the shipped default keeps the MCP server
 * completely absent instead of merely unauthenticated:</p>
 *
 * <ul>
 *   <li>no {@link McpSyncServer} bean is created (no transport, no tool registration),</li>
 *   <li>{@code /api/ai/mcp/tools} still answers an ADMIN with {@code enabled=false} and an empty
 *       {@code tools} array,</li>
 *   <li>{@code /mcp} is not even routed, so an ADMIN token gets {@code 404} rather than a live MCP
 *       endpoint.</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:ai_mcp_disabled;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.jpa.show-sql=false",
        // Both secrets satisfy SecuritySecretPolicy: 64 bytes, no documented demo/default fragment.
        "cloudclinic.jwt.signing-secret=9f2b7c4e1a8d5f3b6c0e9a2d7f4b1c8e5a3d0f6b9c2e7a4d1f8b5c3e0a6d9f2c",
        "cloudclinic.service-token.secret=4c1e8b5d2f9a6c3e0b7d4a1f8c5e2b9d6a3f0c7e4b1d8a5f2c9e6b3d0a7f4c1e"
})
class MedicalMcpServerDisabledTest {

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private ObjectProvider<McpSyncServer> mcpSyncServerProvider;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    @DisplayName("the shipped default creates no McpSyncServer bean")
    void defaultConfigurationCreatesNoMcpSyncServerBean() {
        // Assert on the bean type itself: a disabled server must leave no transport, no sync
        // server and therefore no tool registration in the application context.
        assertThat(applicationContext.getBeanNamesForType(McpSyncServer.class)).isEmpty();
        assertThat(mcpSyncServerProvider.getIfAvailable()).isNull();
        assertThat(applicationContext.getBeanNamesForType(
                com.neusoft.cloudclinic.ai.mcp.MedicalMcpToolService.class))
                .as("the read-only tool service stays available for metadata even while disabled")
                .hasSize(1);
    }

    @Test
    @DisplayName("ADMIN sees enabled=false with an empty tool list on /api/ai/mcp/tools")
    void adminReadsDisabledMetadataWithEmptyToolList() throws Exception {
        ResponseEntity<String> response = restTemplate.exchange("/api/ai/mcp/tools", HttpMethod.GET,
                new HttpEntity<>(authorizationHeaders(adminToken())), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode data = objectMapper.readTree(response.getBody()).path("data");
        assertThat(data.path("enabled").asBoolean()).isFalse();
        assertThat(data.path("serverName").asText()).isEqualTo("cloudclinic-his-mcp-server");
        assertThat(data.path("tools").isArray()).isTrue();
        assertThat(data.path("tools")).isEmpty();
        System.out.println("[phase3-mcp-disabled] /api/ai/mcp/tools -> " + response.getStatusCode().value()
                + " enabled=" + data.path("enabled").asBoolean()
                + " tools=" + data.path("tools").size()
                + " body=" + response.getBody());
    }

    @Test
    @DisplayName("ADMIN requesting /mcp gets 404 because the MCP transport is not routed")
    void adminRequestToMcpEndpointIsNotFound() {
        HttpHeaders headers = authorizationHeaders(adminToken());
        headers.setAccept(java.util.List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM));
        headers.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<String> response = restTemplate.exchange("/mcp", HttpMethod.POST,
                new HttpEntity<>(initializePayload(), headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        System.out.println("[phase3-mcp-disabled] POST /mcp -> " + response.getStatusCode().value());
    }

    private String adminToken() {
        return jwtTokenProvider.generateAccessToken(1L, "ADMIN", Set.of("ADMIN"), null, 11L, 1L, 1L,
                "default", 1L, 1L);
    }

    private HttpHeaders authorizationHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return headers;
    }

    private String initializePayload() {
        return """
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",
                "capabilities":{},"clientInfo":{"name":"mcp-disabled-test","version":"1.0.0"}}}
                """.replace("\n", "");
    }
}