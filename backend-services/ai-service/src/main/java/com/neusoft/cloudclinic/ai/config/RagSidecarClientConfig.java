package com.neusoft.cloudclinic.ai.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Builds the dedicated {@code RestClient} for the optional TCM pharmacopoeia RAG sidecar.
 *
 * <p>The client bean is explicitly qualified so it coexists with the seven downstream clients and
 * the LangGraph sidecar client. {@link HttpClient.Version#HTTP_1_1} is mandatory: the Java HttpClient
 * defaults to an h2c upgrade on plain {@code http://}, which Python uvicorn rejects and which can
 * drop the JSON body of a POST request. Keeping the builder out of the bean signature lets tests bind
 * a {@code MockRestServiceServer} to their own builder.</p>
 */
@Configuration
public class RagSidecarClientConfig {

    @Bean
    @Qualifier("ragSidecarRestClient")
    public RestClient ragSidecarRestClient(RagSidecarProperties properties) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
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
