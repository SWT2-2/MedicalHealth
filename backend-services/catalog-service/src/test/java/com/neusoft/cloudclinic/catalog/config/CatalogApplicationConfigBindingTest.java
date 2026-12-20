package com.neusoft.cloudclinic.catalog.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/** DEF-015: catalog-service must bind the standard AI_SERVICE_URL environment name. */
class CatalogApplicationConfigBindingTest {

    @Test
    @SuppressWarnings("unchecked")
    void aiServiceUrlFallsBackToStandardEnvironmentVariable() throws Exception {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("application.yml")) {
            assertThat(input).isNotNull();
            Map<String, Object> root = new Yaml().load(input);
            Map<String, Object> services = (Map<String, Object>) root.get("services");
            Map<String, Object> ai = (Map<String, Object>) services.get("ai");

            assertThat(ai.get("base-url")).isEqualTo("${AI_SERVICE_URL:http://127.0.0.1:8112}");
        }
    }
}
