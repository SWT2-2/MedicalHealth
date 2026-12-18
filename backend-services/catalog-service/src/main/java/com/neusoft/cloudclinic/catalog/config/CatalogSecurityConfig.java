package com.neusoft.cloudclinic.catalog.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.catalog.security.CatalogJwtAuthenticationFilter;
import com.neusoft.cloudclinic.catalog.security.CurrentUserHolderCleanupFilter;
import com.neusoft.cloudclinic.catalog.security.JsonAuthenticationEntryPoint;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class CatalogSecurityConfig {

    @Bean
    public SecurityFilterChain catalogSecurityFilterChain(HttpSecurity http,
            CatalogJwtAuthenticationFilter jwtFilter,
            JsonAuthenticationEntryPoint entryPoint,
            CurrentUserHolderCleanupFilter cleanupFilter) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(entryPoint))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                "/swagger-ui.html",
                                "/swagger-ui/**",
                                "/v3/api-docs/**",
                                "/doc.html",
                                "/webjars/**",
                                "/knife4j/**",
                                "/actuator/health",
                                // Prometheus scrapes this over the Docker internal network only; the
                                // API gateway never routes /actuator/**, so it is not publicly exposed.
                                "/actuator/prometheus",
                                "/api/internal/catalog/**")
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .addFilterBefore(cleanupFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(jwtFilter, CurrentUserHolderCleanupFilter.class)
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
    public CatalogJwtAuthenticationFilter catalogJwtAuthenticationFilter(
            JwtTokenProvider jwtTokenProvider, ObjectMapper objectMapper) {
        return new CatalogJwtAuthenticationFilter(jwtTokenProvider, objectMapper);
    }

    @Bean
    public JsonAuthenticationEntryPoint jsonAuthenticationEntryPoint(ObjectMapper objectMapper) {
        return new JsonAuthenticationEntryPoint(objectMapper);
    }
}
