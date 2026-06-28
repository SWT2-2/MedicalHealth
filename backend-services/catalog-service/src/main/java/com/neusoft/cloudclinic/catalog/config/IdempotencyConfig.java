package com.neusoft.cloudclinic.catalog.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.application.IdempotencyService;
import com.neusoft.cloudclinic.common.repository.IdempotencyRecordRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class IdempotencyConfig {

    @Bean
    IdempotencyService idempotencyService(IdempotencyRecordRepository idempotencyRecordRepository,
            ObjectMapper objectMapper) {
        return new IdempotencyService(idempotencyRecordRepository, objectMapper);
    }
}
