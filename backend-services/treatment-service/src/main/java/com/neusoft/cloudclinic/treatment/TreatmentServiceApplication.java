package com.neusoft.cloudclinic.treatment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication(scanBasePackages = "com.neusoft.cloudclinic")
@ConfigurationPropertiesScan(basePackages = "com.neusoft.cloudclinic")
@EntityScan({
        "com.neusoft.cloudclinic.treatment.domain",
        "com.neusoft.cloudclinic.common.domain"
})
@EnableJpaRepositories({
        "com.neusoft.cloudclinic.treatment.repository",
        "com.neusoft.cloudclinic.common.repository"
})
public class TreatmentServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(TreatmentServiceApplication.class, args);
    }
}
