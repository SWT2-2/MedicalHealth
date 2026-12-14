package com.neusoft.cloudclinic.ai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = {"com.neusoft.cloudclinic.ai", "com.neusoft.cloudclinic.common"})
@ConfigurationPropertiesScan(basePackages = "com.neusoft.cloudclinic")
@EntityScan({"com.neusoft.cloudclinic.ai.domain", "com.neusoft.cloudclinic.common.domain"})
@EnableJpaRepositories({"com.neusoft.cloudclinic.ai.repository", "com.neusoft.cloudclinic.common.repository"})
@EnableScheduling
public class AiServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiServiceApplication.class, args);
    }
}
