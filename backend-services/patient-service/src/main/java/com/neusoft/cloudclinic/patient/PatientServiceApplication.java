package com.neusoft.cloudclinic.patient;

import com.neusoft.cloudclinic.patient.config.AiClientProperties;
import com.neusoft.cloudclinic.patient.config.AuthClientProperties;
import com.neusoft.cloudclinic.patient.config.CatalogClientProperties;
import org.springframework.boot.SpringApplication;
import com.neusoft.cloudclinic.common.application.EventOpsApplicationService;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@Import(EventOpsApplicationService.class)
@EnableConfigurationProperties({AuthClientProperties.class, CatalogClientProperties.class, AiClientProperties.class})
@EntityScan({"com.neusoft.cloudclinic.patient.domain", "com.neusoft.cloudclinic.common.domain"})
@EnableJpaRepositories({"com.neusoft.cloudclinic.patient.repository", "com.neusoft.cloudclinic.common.repository"})
public class PatientServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(PatientServiceApplication.class, args);
    }
}
