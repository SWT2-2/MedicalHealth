package com.neusoft.cloudclinic.auth.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(LoginLockProperties.class)
public class LoginLockConfig {
}
