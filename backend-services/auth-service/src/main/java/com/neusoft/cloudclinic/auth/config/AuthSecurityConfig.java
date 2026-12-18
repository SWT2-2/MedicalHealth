package com.neusoft.cloudclinic.auth.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.auth.repository.UserAccountRepository;
import com.neusoft.cloudclinic.auth.security.AuthJwtAuthenticationFilter;
import com.neusoft.cloudclinic.auth.security.JsonAuthenticationEntryPoint;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class AuthSecurityConfig {

    @Bean
    public SecurityFilterChain authSecurityFilterChain(HttpSecurity http,
            AuthJwtAuthenticationFilter authJwtAuthenticationFilter,
            JsonAuthenticationEntryPoint jsonAuthenticationEntryPoint) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(jsonAuthenticationEntryPoint))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                "/api/auth/login",
                                "/api/auth/captcha",
                                "/api/auth/refresh",
                                "/api/auth/internal/patient/**",
                                "/api/internal/auth/**",
                                "/swagger-ui.html",
                                "/swagger-ui/**",
                                "/v3/api-docs/**",
                                "/doc.html",
                                "/webjars/**",
                                "/knife4j/**",
                                "/actuator/health",
                                // Prometheus scrapes this over the Docker internal network only; the
                                // API gateway never routes /actuator/**, so it is not publicly exposed.
                                "/actuator/prometheus")
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .addFilterBefore(authJwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .build();
    }

    @Bean
    public AuthJwtAuthenticationFilter authJwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider,
            UserAccountRepository userAccountRepository,
            ObjectMapper objectMapper) {
        return new AuthJwtAuthenticationFilter(jwtTokenProvider, userAccountRepository, objectMapper);
    }

    @Bean
    public JsonAuthenticationEntryPoint jsonAuthenticationEntryPoint(ObjectMapper objectMapper) {
        return new JsonAuthenticationEntryPoint(objectMapper);
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
