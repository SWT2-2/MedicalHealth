package com.neusoft.cloudclinic.medicalrecord;

import com.neusoft.cloudclinic.common.notification.NotificationClientProperties;
import com.neusoft.cloudclinic.medicalrecord.config.AiClientProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication(scanBasePackages = "com.neusoft.cloudclinic")
@EnableConfigurationProperties({AiClientProperties.class, NotificationClientProperties.class})
@EntityScan({
        "com.neusoft.cloudclinic.medicalrecord.domain",
        "com.neusoft.cloudclinic.common.domain"
})
@EnableJpaRepositories({
        "com.neusoft.cloudclinic.medicalrecord.repository",
        "com.neusoft.cloudclinic.common.repository"
})
public class MedicalRecordServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(MedicalRecordServiceApplication.class, args);
    }
}
