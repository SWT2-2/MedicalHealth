package com.neusoft.cloudclinic.ai.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(DeepSeekAiProperties.class)
public class DeepSeekAiConfiguration {
}
