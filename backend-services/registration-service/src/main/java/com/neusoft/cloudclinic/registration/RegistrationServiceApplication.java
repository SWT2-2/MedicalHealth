package com.neusoft.cloudclinic.registration;

import com.neusoft.cloudclinic.registration.config.BillingClientProperties;
import com.neusoft.cloudclinic.registration.config.CatalogClientProperties;
import com.neusoft.cloudclinic.registration.config.OutpatientClientProperties;
import com.neusoft.cloudclinic.registration.config.PatientClientProperties;
import org.springframework.boot.SpringApplication;
import com.neusoft.cloudclinic.common.application.EventOpsApplicationService;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@Import(EventOpsApplicationService.class)
@ConfigurationPropertiesScan(basePackages = "com.neusoft.cloudclinic")
@EnableConfigurationProperties({BillingClientProperties.class, PatientClientProperties.class,
        OutpatientClientProperties.class, CatalogClientProperties.class})
@EnableScheduling
@EntityScan({"com.neusoft.cloudclinic.registration.domain", "com.neusoft.cloudclinic.common.domain"})
@EnableJpaRepositories({"com.neusoft.cloudclinic.registration.repository", "com.neusoft.cloudclinic.common.repository"})
public class RegistrationServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(RegistrationServiceApplication.class, args);
    }
}
