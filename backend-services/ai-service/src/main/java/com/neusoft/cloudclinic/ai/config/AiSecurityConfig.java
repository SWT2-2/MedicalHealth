package com.neusoft.cloudclinic.ai.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neusoft.cloudclinic.ai.security.AiJwtAuthenticationFilter;
import com.neusoft.cloudclinic.ai.security.CurrentUserHolderCleanupFilter;
import com.neusoft.cloudclinic.ai.security.JsonAuthenticationEntryPoint;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class AiSecurityConfig {

    @Bean
    public SecurityFilterChain aiSecurityFilterChain(HttpSecurity http, AiJwtAuthenticationFilter jwtFilter,
            JsonAuthenticationEntryPoint entryPoint, CurrentUserHolderCleanupFilter cleanupFilter) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(entryPoint))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**", "/doc.html",
                                "/webjars/**", "/knife4j/**", "/actuator/health",
                                // Scraped by Prometheus over the Docker internal network only; the API
                                // gateway never routes /actuator/**, so this is not publicly reachable.
                                "/actuator/prometheus", "/api/internal/ai/**",
                                "/api/ai/stream-sessions/*/events")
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
    public AiJwtAuthenticationFilter aiJwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider,
            ObjectMapper objectMapper) {
        return new AiJwtAuthenticationFilter(jwtTokenProvider, objectMapper);
    }

    @Bean
    public JsonAuthenticationEntryPoint jsonAuthenticationEntryPoint(ObjectMapper objectMapper) {
        return new JsonAuthenticationEntryPoint(objectMapper);
    }
}
