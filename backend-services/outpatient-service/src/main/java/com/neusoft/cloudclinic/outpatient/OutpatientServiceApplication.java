package com.neusoft.cloudclinic.outpatient;

import com.neusoft.cloudclinic.outpatient.config.BillingClientProperties;
import com.neusoft.cloudclinic.outpatient.config.CatalogClientProperties;
import com.neusoft.cloudclinic.outpatient.config.AiClientProperties;
import com.neusoft.cloudclinic.outpatient.config.MedicalRecordClientProperties;
import com.neusoft.cloudclinic.outpatient.config.PatientClientProperties;
import com.neusoft.cloudclinic.outpatient.config.RegistrationClientProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication(scanBasePackages = "com.neusoft.cloudclinic")
@EnableConfigurationProperties({BillingClientProperties.class, AiClientProperties.class,
        PatientClientProperties.class, RegistrationClientProperties.class, MedicalRecordClientProperties.class,
        CatalogClientProperties.class})
@EntityScan({
        "com.neusoft.cloudclinic.outpatient.domain",
        "com.neusoft.cloudclinic.common.domain"
})
@EnableJpaRepositories({
        "com.neusoft.cloudclinic.outpatient.repository",
        "com.neusoft.cloudclinic.common.repository"
})
public class OutpatientServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(OutpatientServiceApplication.class, args);
    }
}
