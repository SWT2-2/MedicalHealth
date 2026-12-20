package com.neusoft.cloudclinic.pharmacy.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/** DEF-015: pharmacy-service must bind the standard MEDICAL_RECORD_SERVICE_URL environment name. */
class PharmacyApplicationConfigBindingTest {

    @Test
    @SuppressWarnings("unchecked")
    void medicalRecordServiceUrlFallsBackToStandardEnvironmentVariable() throws Exception {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("application.yml")) {
            assertThat(input).isNotNull();
            Map<String, Object> root = new Yaml().load(input);
            Map<String, Object> services = (Map<String, Object>) root.get("services");
            Map<String, Object> medicalRecord = (Map<String, Object>) services.get("medical-record");

            assertThat(medicalRecord.get("base-url"))
                    .isEqualTo("${MEDICAL_RECORD_SERVICE_URL:http://127.0.0.1:8111}");
        }
    }
}
