package com.neusoft.cloudclinic.ai.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * Guards the configuration wiring that the seven downstream clients depend on: application.yml must
 * map the existing {@code *_SERVICE_URL} environment variables onto
 * {@code cloudclinic.ai.downstream.*} with the documented 3s/8s timeouts, and the DeepSeek model must
 * come from {@code DEEPSEEK_MODEL} (default {@code deepseek-chat}).
 */
class AiDownstreamConfigurationContractTest {

    @Test
    void applicationYmlMapsAllSevenDownstreamServices() throws Exception {
        Map<String, Object> downstream = downstreamSection();

        assertThat(downstream.get("connect-timeout-ms")).isEqualTo(3000);
        assertThat(downstream.get("read-timeout-ms")).isEqualTo(8000);

        Map<String, String> expected = Map.of(
                "catalog", "${CATALOG_SERVICE_URL:http://127.0.0.1:8102}",
                "patient", "${PATIENT_SERVICE_URL:http://127.0.0.1:8103}",
                "outpatient", "${OUTPATIENT_SERVICE_URL:http://127.0.0.1:8105}",
                "medical-tech", "${MEDICAL_TECH_SERVICE_URL:http://127.0.0.1:8106}",
                "registration", "${REGISTRATION_SERVICE_URL:http://127.0.0.1:8104}",
                "prescription", "${PRESCRIPTION_SERVICE_URL:http://127.0.0.1:8108}",
                "medical-record", "${MEDICAL_RECORD_SERVICE_URL:http://127.0.0.1:8111}");

        assertThat(downstream.keySet()).containsAll(expected.keySet());
        expected.forEach((name, url) -> assertThat(baseUrlOf(downstream, name)).isEqualTo(url));
    }

    @Test
    void deepSeekModelComesFromEnvironmentWithDeepseekChatDefault() throws Exception {
        Map<String, Object> deepseek = deepSeekSection();

        assertThat(deepseek.get("model")).isEqualTo("${DEEPSEEK_MODEL:deepseek-chat}");
        assertThat(new DeepSeekAiProperties().getModel()).isEqualTo("deepseek-chat");
    }

    @Test
    void propertiesDefaultsMatchTheDocumentedTimeouts() {
        AiDownstreamProperties properties = new AiDownstreamProperties();

        assertThat(properties.getConnectTimeoutMs()).isEqualTo(3000);
        assertThat(properties.getReadTimeoutMs()).isEqualTo(8000);
        assertThat(List.of(properties.getCatalog(), properties.getPatient(), properties.getOutpatient(),
                properties.getMedicalTech(), properties.getRegistration(), properties.getPrescription(),
                properties.getMedicalRecord())).hasSize(7).allSatisfy(downstream ->
                assertThat(downstream.getBaseUrl()).isNotBlank());
    }

    private Map<String, Object> downstreamSection() throws Exception {
        Map<String, Object> cloudclinic = cloudclinicSection();
        Map<String, Object> ai = asMap(cloudclinic.get("ai"));
        return asMap(ai.get("downstream"));
    }

    private Map<String, Object> deepSeekSection() throws Exception {
        Map<String, Object> cloudclinic = cloudclinicSection();
        Map<String, Object> ai = asMap(cloudclinic.get("ai"));
        return asMap(ai.get("deepseek"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> cloudclinicSection() throws Exception {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("application.yml")) {
            assertThat(input).as("application.yml must be on the classpath").isNotNull();
            Map<String, Object> root = new Yaml().load(input);
            return asMap(root.get("cloudclinic"));
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private String baseUrlOf(Map<String, Object> downstream, String name) {
        return (String) asMap(downstream.get(name)).get("base-url");
    }
}