package com.neusoft.cloudclinic.ai.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Builds the dedicated {@code RestClient} for the optional LangGraph sidecar.
 *
 * <p>{@link AiDownstreamClientConfig} already declares seven unnamed-by-type {@code RestClient}
 * beans. This bean therefore carries the explicit {@code langchainSidecarRestClient} qualifier and
 * the client injects it with the same qualifier, so the two configurations never fight over the
 * {@code RestClient} type. The builder is kept out of the bean signature on purpose: tests bind a
 * {@code MockRestServiceServer} to their own builder and construct the client directly.</p>
 */
@Configuration
public class LangChainSidecarClientConfig {

    @Bean
    @Qualifier("langchainSidecarRestClient")
    public RestClient langchainSidecarRestClient(LangChainSidecarProperties properties) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                // Force HTTP/1.1: Java HttpClient defaults to HTTP/2 h2c upgrade on plain http://,
                // which Python uvicorn rejects and drops the POST JSON body with 422.
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .build());
        requestFactory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));
        return RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .requestFactory(requestFactory)
                .build();
    }
}