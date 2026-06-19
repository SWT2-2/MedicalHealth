package com.neusoft.cloudclinic.notification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication(scanBasePackages = {"com.neusoft.cloudclinic.notification", "com.neusoft.cloudclinic.common"})
@ConfigurationPropertiesScan(basePackages = "com.neusoft.cloudclinic")
@EntityScan({"com.neusoft.cloudclinic.notification.domain", "com.neusoft.cloudclinic.common.domain"})
@EnableJpaRepositories({"com.neusoft.cloudclinic.notification.repository", "com.neusoft.cloudclinic.common.repository"})
public class NotificationServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(NotificationServiceApplication.class, args);
    }
}
