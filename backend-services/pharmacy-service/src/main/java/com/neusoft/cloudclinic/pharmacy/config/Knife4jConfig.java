package com.neusoft.cloudclinic.pharmacy.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class Knife4jConfig {

    @Bean
    public OpenAPI pharmacyOpenApi() {
        return new OpenAPI().info(new Info()
                .title("CloudClinic Pharmacy Service")
                .description("Pharmacy inventory maintenance, dispense preparation, dispensing, return and transaction APIs")
                .version("0.0.1"));
    }
}
