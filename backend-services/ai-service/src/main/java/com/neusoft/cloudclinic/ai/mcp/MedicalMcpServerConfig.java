package com.neusoft.cloudclinic.ai.mcp;

import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the read-only medical tools with the Spring AI MCP server.
 *
 * <p>The bean only exists when {@code spring.ai.mcp.server.enabled=true}: with the default
 * {@code false} value nothing is published, no MCP transport is created and {@code /mcp} is not
 * routed at all. The tools themselves live on the always-present
 * {@link MedicalMcpToolService} so the metadata endpoint can describe them without booting the
 * server.</p>
 */
@Configuration
@ConditionalOnProperty(prefix = "spring.ai.mcp.server", name = "enabled", havingValue = "true")
public class MedicalMcpServerConfig {

    @Bean
    public MethodToolCallbackProvider medicalMcpToolCallbackProvider(MedicalMcpToolService medicalMcpToolService) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(medicalMcpToolService)
                .build();
    }
}