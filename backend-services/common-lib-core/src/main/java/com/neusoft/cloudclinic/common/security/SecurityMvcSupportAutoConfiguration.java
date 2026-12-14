package com.neusoft.cloudclinic.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

@AutoConfiguration(after = SecurityAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(name = {
        "org.springframework.web.servlet.config.annotation.WebMvcConfigurer",
        "jakarta.servlet.http.HttpServletRequest"
})
public class SecurityMvcSupportAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public CurrentUserArgumentResolver currentUserArgumentResolver(JwtTokenProvider jwtTokenProvider) {
        return new CurrentUserArgumentResolver(jwtTokenProvider);
    }

    @Bean
    @ConditionalOnMissingBean(name = "currentUserWebMvcConfigurer")
    public CurrentUserWebMvcConfigurerFactoryBean currentUserWebMvcConfigurer(
            ObjectProvider<CurrentUserArgumentResolver> resolverProvider) {
        return new CurrentUserWebMvcConfigurerFactoryBean(resolverProvider, "org.springframework.web.servlet.config.annotation.WebMvcConfigurer");
    }

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    @ConditionalOnMissingBean(name = "commonCurrentUserCleanupFilter")
    public OncePerRequestFilter commonCurrentUserCleanupFilter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                    FilterChain filterChain) throws ServletException, IOException {
                try {
                    filterChain.doFilter(request, response);
                } finally {
                    CurrentUserHolder.clear();
                }
            }
        };
    }
}
