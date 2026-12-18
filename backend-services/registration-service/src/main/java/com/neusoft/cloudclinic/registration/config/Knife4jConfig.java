package com.neusoft.cloudclinic.registration.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class Knife4jConfig {

    @Bean
    public OpenAPI registrationOpenApi() {
        return new OpenAPI().info(new Info()
                .title("registration-service API")
                .description("Registration, cancellation, waiting queue calling and compensation APIs")
                .version("v1"));
    }

    @Bean
    public GroupedOpenApi registrationGroup() {
        return GroupedOpenApi.builder()
                .group("挂号候诊接口")
                .pathsToMatch("/api/registrations/**", "/api/registration/**")
                .build();
    }

    @Bean
    public GroupedOpenApi internalRegistrationGroup() {
        return GroupedOpenApi.builder()
                .group("挂号内部接口")
                .pathsToMatch("/api/internal/registration/**")
                .build();
    }
}
