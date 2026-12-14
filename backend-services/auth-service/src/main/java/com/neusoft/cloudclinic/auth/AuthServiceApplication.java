package com.neusoft.cloudclinic.auth;

import org.springframework.boot.SpringApplication;
import com.neusoft.cloudclinic.common.application.EventOpsApplicationService;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

import com.neusoft.cloudclinic.common.exception.GlobalExceptionHandler;

@SpringBootApplication
@EntityScan({
        "com.neusoft.cloudclinic.auth.domain",
        "com.neusoft.cloudclinic.common.domain"
})
@EnableJpaRepositories({
        "com.neusoft.cloudclinic.auth.repository",
        "com.neusoft.cloudclinic.common.repository"
})
@Import({GlobalExceptionHandler.class, EventOpsApplicationService.class})
public class AuthServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AuthServiceApplication.class, args);
    }
}
