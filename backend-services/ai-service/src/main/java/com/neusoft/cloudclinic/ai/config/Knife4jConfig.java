package com.neusoft.cloudclinic.ai.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class Knife4jConfig {

    @Bean
    public OpenAPI aiOpenApi() {
        return new OpenAPI().info(new Info()
                .title("CloudClinic AI Service")
                .description("Unified AI scenario, prompt, RAG and streaming APIs backed by configured model providers")
                .version("0.0.1"));
    }
}
