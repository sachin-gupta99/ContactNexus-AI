package com.sachingupta.contactnexus.ai.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.ssm.SsmClient;
import software.amazon.awssdk.services.ssm.model.GetParameterRequest;
import software.amazon.awssdk.services.ssm.model.ParameterNotFoundException;

/**
 * Reads a parameter from AWS SSM Parameter Store by its exact name, decrypting
 * SecureStrings. Config beans call it once at startup; a missing parameter fails
 * startup with its name. Values are never logged.
 *
 * <p>IAM: needs {@code ssm:GetParameter} on the parameters it reads.
 */
@Service
@RequiredArgsConstructor
public class ParameterStoreService {

    private final SsmClient ssmClient;

    public String getParameterValue(String parameterName) {
        GetParameterRequest request = GetParameterRequest.builder()
                .name(parameterName)
                .withDecryption(true)
                .build();
        try {
            return ssmClient.getParameter(request).parameter().value();
        } catch (ParameterNotFoundException e) {
            throw new IllegalStateException("SSM parameter not found: " + parameterName
                    + " (region " + ssmClient.serviceClientConfiguration().region() + ")", e);
        }
    }
}
