package com.neusoft.cloudclinic.ai.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.client.AiCatalogClient;
import com.neusoft.cloudclinic.ai.client.AiCatalogClient.Department;
import com.neusoft.cloudclinic.ai.client.AiCatalogClient.Medicine;
import com.neusoft.cloudclinic.ai.domain.AiClinicalRule;
import com.neusoft.cloudclinic.ai.domain.AiDrugSafetyRule;
import com.neusoft.cloudclinic.ai.domain.DrugRiskLevel;
import com.neusoft.cloudclinic.ai.repository.AiClinicalRuleRepository;
import com.neusoft.cloudclinic.ai.repository.AiDrugSafetyRuleRepository;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Phase 3 acceptance test for the MCP server when it is switched on
 * ({@code spring.ai.mcp.server.enabled=true}).
 *
 * <p>The whole application context runs against H2 with Flyway off, so the MCP server, its
 * Streamable HTTP transport at {@code /mcp} and the {@code ToolCallbackProvider} are the real
 * production beans. Only the cross-service catalog client is mocked, because this test must never
 * reach catalog-service.</p>
 *
 * <p>Covered contract:</p>
 * <ol>
 *   <li>exactly four read-only tools are registered and each one really works when invoked,</li>
 *   <li>{@code /mcp} and {@code /api/ai/mcp/tools} answer {@code 401} anonymously,</li>
 *   <li>a PATIENT token is authenticated but not authorized ({@code 403}),</li>
 *   <li>ADMIN/DOCTOR can read the metadata and a real JSON-RPC {@code initialize} handshake at
 *       {@code /mcp} returns a session id from the {@code cloudclinic-his-mcp-server}.</li>
 * </ol>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:ai_mcp_enabled;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.jpa.show-sql=false",
        // Both secrets satisfy SecuritySecretPolicy: 64 bytes, no documented demo/default fragment.
        "cloudclinic.jwt.signing-secret=9f2b7c4e1a8d5f3b6c0e9a2d7f4b1c8e5a3d0f6b9c2e7a4d1f8b5c3e0a6d9f2c",
        "cloudclinic.service-token.secret=4c1e8b5d2f9a6c3e0b7d4a1f8c5e2b9d6a3f0c7e4b1d8a5f2c9e6b3d0a7f4c1e",
        "spring.ai.mcp.server.enabled=true"
})
class MedicalMcpServerEnabledTest {

    private static final String CLINICAL_RULE_CODE = "URI_OUTPATIENT";
    private static final String DDI_RULE_CODE = "DDI-ASPIRIN-WARFARIN";

    @MockitoBean
    private AiCatalogClient aiCatalogClient;

    @Autowired
    @Qualifier("medicalMcpToolCallbackProvider")
    private ToolCallbackProvider toolCallbackProvider;

    @Autowired
    private AiClinicalRuleRepository clinicalRuleRepository;

    @Autowired
    private AiDrugSafetyRuleRepository drugSafetyRuleRepository;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TestRestTemplate restTemplate;

    @BeforeEach
    void seedReferenceData() {
        if (clinicalRuleRepository.findByRuleCode(CLINICAL_RULE_CODE).isEmpty()) {
            AiClinicalRule rule = new AiClinicalRule();
            rule.setRuleCode(CLINICAL_RULE_CODE);
            rule.setVersion("2026.1");
            rule.setName("门诊诊疗规范");
            rule.setRequiredFieldsJson("[\"chiefComplaint\",\"vitalSigns\"]");
            rule.setWorkflowStepsJson("[\"采集主诉\",\"体格检查\",\"开具医嘱\"]");
            rule.setPromptFragment("请依据门诊诊疗规范生成记录。");
            rule.setEnabled(true);
            clinicalRuleRepository.saveAndFlush(rule);
        }
        boolean ddiRuleExists = drugSafetyRuleRepository.findAllByOrderByRuleCodeAsc().stream()
                .anyMatch(existing -> DDI_RULE_CODE.equals(existing.getRuleCode()));
        if (!ddiRuleExists) {
            AiDrugSafetyRule ddiRule = new AiDrugSafetyRule();
            ddiRule.setRuleCode(DDI_RULE_CODE);
            ddiRule.setRuleType("INTERACTION");
            ddiRule.setMedicineCodeA("MED-ASPIRIN");
            ddiRule.setGenericNameA("阿司匹林");
            ddiRule.setMedicineCodeB("MED-WARFARIN");
            ddiRule.setGenericNameB("华法林");
            ddiRule.setRiskLevel(DrugRiskLevel.HIGH);
            ddiRule.setWarningMessage("阿司匹林与华法林联用显著增加出血风险");
            ddiRule.setClinicalAdvice("如需联用请监测凝血功能并评估出血风险");
            ddiRule.setEnabled(true);
            drugSafetyRuleRepository.saveAndFlush(ddiRule);
        }
    }

    @Test
    @DisplayName("exactly four read-only tools are registered and every tool returns its real result")
    void fourReadOnlyToolsAreRegisteredAndInvokable() throws Exception {
        ToolCallback[] toolCallbacks = toolCallbackProvider.getToolCallbacks();
        assertThat(toolCallbacks).hasSize(4);

        Map<String, ToolCallback> callbacks = Arrays.stream(toolCallbacks)
                .collect(Collectors.toMap(callback -> callback.getToolDefinition().name(),
                        Function.identity(), (left, right) -> left, LinkedHashMap::new));
        assertThat(callbacks).containsOnlyKeys("listDepartments", "searchMedicines", "checkDrugInteractions",
                "resolveClinicalRule");
        // A tool without a description would be unusable by an MCP client, and every registered
        // tool must carry one.
        assertThat(callbacks.values())
                .allSatisfy(callback -> assertThat(callback.getToolDefinition().description()).isNotBlank());

        stubCatalog();
        List<Department> departments = List.of(new Department(1L, "DEPT-OPD", "门诊内科", "CLINICAL",
                "1号楼2层", true, "咳嗽,发热", "ENABLED"));
        when(aiCatalogClient.listDepartments(anyString())).thenReturn(departments);
        when(aiCatalogClient.searchMedicines(any(), any(), any(), anyString()))
                .thenReturn(List.of(new Medicine(11L, "MED-AMOX-001", "阿莫西林胶囊", "阿莫仙", "0.25g*24粒",
                        "胶囊", "盒", new BigDecimal("18.50"), "ENABLED")));

        Map<String, Object> departmentResult = invoke(callbacks, "listDepartments", "{}");
        assertThat(asInt(departmentResult.get("count"))).isEqualTo(1);
        List<Map<String, Object>> departmentList = asMapList(departmentResult.get("departments"));
        assertThat(departmentList).hasSize(1);
        assertThat(departmentList.get(0).get("name")).isEqualTo("门诊内科");
        assertThat(departmentList.get(0).get("code")).isEqualTo("DEPT-OPD");

        Map<String, Object> medicineResult = invoke(callbacks, "searchMedicines",
                "{\"keyword\":\"阿莫西林\",\"dosageForm\":\"胶囊\",\"limit\":5}");
        assertThat(asInt(medicineResult.get("count"))).isEqualTo(1);
        assertThat(medicineResult.get("keyword")).isEqualTo("阿莫西林");
        assertThat(medicineResult.get("dosageForm")).isEqualTo("胶囊");
        assertThat(asInt(medicineResult.get("limit"))).isEqualTo(5);
        List<Map<String, Object>> medicines = asMapList(medicineResult.get("medicines"));
        assertThat(medicines).hasSize(1);
        assertThat(medicines.get(0).get("medicineCode")).isEqualTo("MED-AMOX-001");

        // Empty input must never look like a clean bill of health: it reports checkedCount=0 and
        // explains that no DDI check ran.
        Map<String, Object> emptyDdiResult = invoke(callbacks, "checkDrugInteractions", "{}");
        assertThat(asInt(emptyDdiResult.get("checkedCount"))).isZero();
        assertThat(asInt(emptyDdiResult.get("findingCount"))).isZero();
        assertThat(emptyDdiResult.get("message")).isEqualTo(MedicalMcpToolService.EMPTY_INPUT_NOTICE);
        assertThat(emptyDdiResult.get("riskLevel")).isEqualTo("LOW");
        assertThat(emptyDdiResult.get("highRisk")).isEqualTo(false);

        Map<String, Object> ddiResult = invoke(callbacks, "checkDrugInteractions",
                "{\"medicineCodes\":[\"MED-ASPIRIN\",\"MED-WARFARIN\"]}");
        assertThat(asInt(ddiResult.get("checkedCount"))).isEqualTo(2);
        assertThat(asInt(ddiResult.get("findingCount"))).isEqualTo(1);
        assertThat(ddiResult.get("riskLevel")).isEqualTo("HIGH");
        assertThat(ddiResult.get("highRisk")).isEqualTo(true);
        // The tool never inspects the patient master record, so it must always say so.
        assertThat(ddiResult.get("allergyHistoryChecked")).isEqualTo(false);
        assertThat(ddiResult.get("scopeNotice")).isEqualTo(MedicalMcpToolService.DDI_ONLY_NOTICE);
        List<Map<String, Object>> findings = asMapList(ddiResult.get("findings"));
        assertThat(findings).hasSize(1);
        assertThat(findings.get(0).get("ruleCode")).isEqualTo(DDI_RULE_CODE);

        Map<String, Object> genericNameDdiResult = invoke(callbacks, "checkDrugInteractions",
                "{\"genericNames\":[\"阿司匹林\",\"华法林\"]}");
        assertThat(asInt(genericNameDdiResult.get("checkedCount"))).isEqualTo(2);
        assertThat(asInt(genericNameDdiResult.get("findingCount"))).isEqualTo(1);

        Map<String, Object> clinicalRuleResult = invoke(callbacks, "resolveClinicalRule",
                "{\"ruleCode\":\"" + CLINICAL_RULE_CODE + "\"}");
        assertThat(clinicalRuleResult.get("ruleCode")).isEqualTo(CLINICAL_RULE_CODE);
        assertThat(clinicalRuleResult.get("version")).isEqualTo("2026.1");
        assertThat(clinicalRuleResult.get("name")).isEqualTo("门诊诊疗规范");
        assertThat((List<?>) clinicalRuleResult.get("requiredFields")).hasSize(2);
        assertThat((List<?>) clinicalRuleResult.get("workflowSteps")).hasSize(3);
        assertThat(clinicalRuleResult.get("enabled")).isEqualTo(true);

        System.out.println("[phase3-mcp-enabled] tools=" + callbacks.keySet()
                + " departments=" + departmentResult.get("count")
                + " medicines=" + medicineResult.get("count")
                + " ddiEmptyChecked=" + emptyDdiResult.get("checkedCount")
                + " ddiChecked=" + ddiResult.get("checkedCount")
                + " ddiRisk=" + ddiResult.get("riskLevel")
                + " ruleCode=" + clinicalRuleResult.get("ruleCode"));
    }

    @Test
    @DisplayName("anonymous callers get 401 on /mcp and /api/ai/mcp/tools")
    void anonymousAccessIsRejected() {
        HttpHeaders mcpHeaders = mcpHeaders(null);

        ResponseEntity<String> mcpResponse = restTemplate.exchange("/mcp", HttpMethod.POST,
                new HttpEntity<>(initializePayload(), mcpHeaders), String.class);
        assertThat(mcpResponse.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(mcpResponse.getBody()).contains("未登录或登录已过期");

        ResponseEntity<String> metaResponse = restTemplate.exchange("/api/ai/mcp/tools", HttpMethod.GET,
                new HttpEntity<>(new HttpHeaders()), String.class);
        assertThat(metaResponse.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        System.out.println("[phase3-mcp-enabled] anonymous /mcp -> " + mcpResponse.getStatusCode().value()
                + " /api/ai/mcp/tools -> " + metaResponse.getStatusCode().value());
    }

    @Test
    @DisplayName("a PATIENT token is authenticated but forbidden on /mcp and /api/ai/mcp/tools")
    void patientAccessIsForbidden() {
        String patientToken = jwtTokenProvider.generateAccessToken(3001L, "PATIENT", Set.of("PATIENT"),
                70001L, null, null, null, "default", 1L, 1L);

        assertThat(jwtTokenProvider.validateToken(patientToken)).isTrue();

        // The PATIENT token authenticates successfully on the unprotected metadata route and is
        // then refused by the controller (403 with the business message), proving the token itself
        // is valid and the refusal comes from RBAC, not from a broken login.
        ResponseEntity<String> metaResponse = restTemplate.exchange("/api/ai/mcp/tools", HttpMethod.GET,
                new HttpEntity<>(authorizationHeaders(patientToken)), String.class);
        assertThat(metaResponse.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(metaResponse.getBody()).contains("only ADMIN, DOCTOR or ROOT roles can read MCP tool metadata");

        // Same for the MCP transport route, which is guarded in AiSecurityConfig itself.
        ResponseEntity<String> mcpResponse = restTemplate.exchange("/mcp", HttpMethod.POST,
                new HttpEntity<>(initializePayload(), mcpHeaders(patientToken)), String.class);
        assertThat(mcpResponse.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(mcpResponse.getHeaders().getFirst("Mcp-Session-Id")).isNull();

        System.out.println("[phase3-mcp-enabled] PATIENT /mcp -> " + mcpResponse.getStatusCode().value()
                + " /api/ai/mcp/tools -> " + metaResponse.getStatusCode().value());

        System.out.println("[phase3-mcp-enabled] PATIENT /mcp -> " + mcpResponse.getStatusCode().value()
                + " /api/ai/mcp/tools -> " + metaResponse.getStatusCode().value());
    }

    @Test
    @DisplayName("ADMIN and DOCTOR read four read-only tool descriptors")
    void clinicalRolesReadToolMetadata() throws Exception {
        for (String role : List.of("ADMIN", "DOCTOR")) {
            ResponseEntity<String> response = restTemplate.exchange("/api/ai/mcp/tools", HttpMethod.GET,
                    new HttpEntity<>(authorizationHeaders(token(role))), String.class);

            assertThat(response.getStatusCode()).as("%s must read MCP metadata", role)
                    .isEqualTo(HttpStatus.OK);
            JsonNode data = objectMapper.readTree(response.getBody()).path("data");
            assertThat(data.path("enabled").asBoolean()).isTrue();
            assertThat(data.path("serverName").asText()).isEqualTo("cloudclinic-his-mcp-server");
            assertThat(data.path("version").asText()).isEqualTo("1.0.0");
            assertThat(data.path("protocol").asText()).isEqualTo("STREAMABLE");
            assertThat(data.path("endpoint").asText()).isEqualTo("/mcp");
            JsonNode tools = data.path("tools");
            assertThat(tools).hasSize(4);
            for (JsonNode tool : tools) {
                assertThat(tool.path("name").asText()).isNotBlank();
                assertThat(tool.path("description").asText()).isNotBlank();
                assertThat(tool.path("readOnly").asBoolean()).as("no MCP tool may write").isTrue();
            }
            List<String> toolNames = new java.util.ArrayList<>();
            tools.forEach(tool -> toolNames.add(tool.path("name").asText()));
            assertThat(toolNames).containsExactlyInAnyOrder("listDepartments", "searchMedicines",
                    "checkDrugInteractions", "resolveClinicalRule");

            System.out.println("[phase3-mcp-enabled] " + role + " /api/ai/mcp/tools -> "
                    + response.getStatusCode().value() + " tools=" + toolNames);
        }
    }

    @Test
    @DisplayName("a real JSON-RPC initialize handshake opens an MCP session")
    void initializeHandshakeCreatesSession() {
        ResponseEntity<String> response = restTemplate.exchange("/mcp", HttpMethod.POST,
                new HttpEntity<>(initializePayload(), mcpHeaders(token("ADMIN"))), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst("Mcp-Session-Id")).isNotBlank();
        assertThat(response.getBody()).contains("cloudclinic-his-mcp-server");
        assertThat(response.getBody()).contains("protocolVersion");

        System.out.println("[phase3-mcp-enabled] initialize -> " + response.getStatusCode().value()
                + " Mcp-Session-Id=" + response.getHeaders().getFirst("Mcp-Session-Id")
                + " body=" + response.getBody());
    }

    private void stubCatalog() {
        when(aiCatalogClient.listDepartments(anyString())).thenReturn(List.of());
        when(aiCatalogClient.searchMedicines(any(), any(), any(), anyString())).thenReturn(List.of());
    }

    private Map<String, Object> invoke(Map<String, ToolCallback> callbacks, String toolName, String json)
            throws Exception {
        String raw = callbacks.get(toolName).call(json);
        Map<String, Object> parsed = objectMapper.readValue(raw, new TypeReference<>() {
        });
        System.out.println("[phase3-mcp-enabled] tool=" + toolName + " input=" + json + " output=" + raw);
        return parsed;
    }

    private int asInt(Object value) {
        return ((Number) value).intValue();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> asMapList(Object value) {
        return (List<Map<String, Object>>) value;
    }

    private String token(String role) {
        Long staffId = "DOCTOR".equals(role) ? 12L : 11L;
        return jwtTokenProvider.generateAccessToken(1L, role, Set.of(role), null, staffId, 1L, 1L,
                "default", 1L, 1L);
    }

    private HttpHeaders authorizationHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return headers;
    }

    /** MCP Streamable HTTP requires both JSON and SSE in {@code Accept}. */
    private HttpHeaders mcpHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        headers.setAccept(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM));
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    private String initializePayload() {
        return """
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",
                "capabilities":{},"clientInfo":{"name":"mcp-enabled-test","version":"1.0.0"}}}
                """.replace("\n", "");
    }
}