package com.sachingupta.contactnexus.ai.auth;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** The HTTP client for ContactNexus-Service, with the configured timeouts. */
@Configuration
@EnableConfigurationProperties(ServiceClientProperties.class)
public class ServiceClientConfig {

    @Bean
    public ContactNexusServiceClient contactNexusServiceClient(ServiceClientProperties props) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(props.connectTimeout());
        requestFactory.setReadTimeout(props.readTimeout());
        return new ContactNexusServiceClient(RestClient.builder().requestFactory(requestFactory), props);
    }
}
