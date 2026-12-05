package com.sachingupta.contactnexus.ai.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.ssm.SsmClient;

/**
 * SSM client for {@link com.sachingupta.contactnexus.ai.service.ParameterStoreService}.
 *
 * <p>The region is pinned ({@code aws.ssm.region}) instead of following
 * {@code AWS_REGION}: the ContactNexus parameters live in ap-south-1, while
 * AWS_REGION may point elsewhere (e.g. us-east-1 for Bedrock).
 * Credentials come from the default provider chain (env vars on Render,
 * ~/.aws/credentials locally, an IAM role on ECS/EC2).
 */
@Configuration
public class AwsSSMConfig {

    @Bean(destroyMethod = "close")
    public SsmClient ssmClient(@Value("${aws.ssm.region}") String region) {
        return SsmClient.builder()
                .region(Region.of(region))
                .credentialsProvider(DefaultCredentialsProvider.builder().build())
                .build();
    }
}
