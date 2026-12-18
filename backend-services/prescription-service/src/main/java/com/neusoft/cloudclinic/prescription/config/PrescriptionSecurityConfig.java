package com.neusoft.cloudclinic.prescription.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import com.neusoft.cloudclinic.prescription.security.CurrentUserHolderCleanupFilter;
import com.neusoft.cloudclinic.prescription.security.JsonAuthenticationEntryPoint;
import com.neusoft.cloudclinic.prescription.security.PrescriptionJwtAuthenticationFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class PrescriptionSecurityConfig {

    @Bean
    public SecurityFilterChain prescriptionSecurityFilterChain(HttpSecurity http,
            PrescriptionJwtAuthenticationFilter jwtFilter, JsonAuthenticationEntryPoint entryPoint,
            CurrentUserHolderCleanupFilter cleanupFilter) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(entryPoint))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**", "/doc.html",
                                "/webjars/**", "/knife4j/**", "/actuator/health",
                                // Prometheus scrapes this over the Docker internal network only; the API
                                // gateway never routes /actuator/**, so it is not publicly exposed.
                                "/actuator/prometheus", "/api/internal/prescription/**")
                        .permitAll()
                        .anyRequest().authenticated())
                .addFilterBefore(cleanupFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .build();
    }

    @Bean
    public CurrentUserHolderCleanupFilter currentUserHolderCleanupFilter() {
        return new CurrentUserHolderCleanupFilter();
    }

    @Bean
    public PrescriptionJwtAuthenticationFilter prescriptionJwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider,
            ObjectMapper objectMapper) {
        return new PrescriptionJwtAuthenticationFilter(jwtTokenProvider, objectMapper);
    }

    @Bean
    public JsonAuthenticationEntryPoint jsonAuthenticationEntryPoint(ObjectMapper objectMapper) {
        return new JsonAuthenticationEntryPoint(objectMapper);
    }
}
