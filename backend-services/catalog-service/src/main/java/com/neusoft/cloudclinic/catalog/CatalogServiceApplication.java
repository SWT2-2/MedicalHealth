package com.neusoft.cloudclinic.catalog;

import com.neusoft.cloudclinic.catalog.config.AuthClientProperties;
import org.springframework.boot.SpringApplication;
import com.neusoft.cloudclinic.common.application.EventOpsApplicationService;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@Import(EventOpsApplicationService.class)
@EnableConfigurationProperties(AuthClientProperties.class)
@EntityScan({"com.neusoft.cloudclinic.catalog.domain", "com.neusoft.cloudclinic.common.domain"})
@EnableJpaRepositories({"com.neusoft.cloudclinic.catalog.repository", "com.neusoft.cloudclinic.common.repository"})
public class CatalogServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(CatalogServiceApplication.class, args);
    }
}
