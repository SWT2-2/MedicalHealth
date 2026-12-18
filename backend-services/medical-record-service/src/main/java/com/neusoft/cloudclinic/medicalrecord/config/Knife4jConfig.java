package com.neusoft.cloudclinic.medicalrecord.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class Knife4jConfig {

    @Bean
    public OpenAPI medicalrecordOpenApi() {
        return new OpenAPI().info(new Info()
                .title("CloudClinic Medical Record Service")
                .description("Medical record draft generation, confirmation, query, archive check and case archive APIs")
                .version("0.0.1"));
    }
}
