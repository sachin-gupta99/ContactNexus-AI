package com.sachingupta.contactnexus.ai.service;

import org.junit.jupiter.api.Test;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.ssm.SsmClient;
import software.amazon.awssdk.services.ssm.SsmServiceClientConfiguration;
import software.amazon.awssdk.services.ssm.model.GetParameterRequest;
import software.amazon.awssdk.services.ssm.model.GetParameterResponse;
import software.amazon.awssdk.services.ssm.model.Parameter;
import software.amazon.awssdk.services.ssm.model.ParameterNotFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ParameterStoreServiceTest {

    private final SsmClient ssm = mock(SsmClient.class);
    private final ParameterStoreService service = new ParameterStoreService(ssm);

    @Test
    void returnsTheDecryptedValue() {
        when(ssm.getParameter(any(GetParameterRequest.class))).thenReturn(GetParameterResponse.builder()
                .parameter(Parameter.builder().name("/a/b").value("secret").build())
                .build());

        assertThat(service.getParameterValue("/a/b")).isEqualTo("secret");
        verify(ssm).getParameter(GetParameterRequest.builder().name("/a/b").withDecryption(true).build());
    }

    @Test
    void missingParameterFailsWithItsNameAndRegion() {
        when(ssm.getParameter(any(GetParameterRequest.class)))
                .thenThrow(ParameterNotFoundException.builder().message("nope").build());
        when(ssm.serviceClientConfiguration())
                .thenReturn(SsmServiceClientConfiguration.builder().region(Region.AP_SOUTH_1).build());

        assertThatThrownBy(() -> service.getParameterValue("/a/missing"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SSM parameter not found: /a/missing (region ap-south-1)")
                .hasCauseInstanceOf(ParameterNotFoundException.class);
    }
}
