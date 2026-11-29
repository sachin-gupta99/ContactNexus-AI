package com.sachingupta.contactnexus.ai.config;

import io.awspring.cloud.parameterstore.ParameterStorePropertySource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import software.amazon.awssdk.services.ssm.SsmClient;
import software.amazon.awssdk.services.ssm.model.GetParametersByPathRequest;
import software.amazon.awssdk.services.ssm.model.GetParametersByPathResponse;
import software.amazon.awssdk.services.ssm.model.Parameter;

import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Uses the real Spring Cloud AWS property source with a mocked SsmClient. */
class ParameterStoreGuardTest {

    private static final String GROQ = "/ContactNexus/ai/groq/?prefix=spring.ai.openai.";
    private static final String RABBIT = "/ContactNexus/ai/rabbitmq/?prefix=spring.rabbitmq.";

    private final SsmClient ssm = mock(SsmClient.class);

    @BeforeEach
    void emptyByDefault() {
        when(ssm.getParametersByPath(any(GetParametersByPathRequest.class)))
                .thenReturn(GetParametersByPathResponse.builder().build());
    }

    @Test
    void prefixMapsParametersOntoSpringProperties() {
        ssmHas("/ContactNexus/ai/groq/", param("/ContactNexus/ai/groq/api-key", "gsk_test"));
        ssmHas("/ContactNexus/ai/rabbitmq/", param("/ContactNexus/ai/rabbitmq/addresses", "amqps://u:p@host/vh"));

        StandardEnvironment env = envWith(GROQ, RABBIT);

        assertThat(env.getProperty("spring.ai.openai.api-key")).isEqualTo("gsk_test");
        assertThat(env.getProperty("spring.rabbitmq.addresses")).isEqualTo("amqps://u:p@host/vh");
        new ParameterStoreGuard(env); // does not throw
    }

    @Test
    void anEmptyPathFailsStartupNamingTheMissingParameter() {
        ssmHas("/ContactNexus/ai/groq/", param("/ContactNexus/ai/groq/api-key", "gsk_test"));

        StandardEnvironment env = envWith(GROQ, RABBIT);

        assertThatThrownBy(() -> new ParameterStoreGuard(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("/ContactNexus/ai/rabbitmq/addresses")
                .hasMessageNotContaining("/ContactNexus/ai/groq/api-key")
                .hasMessageNotContaining("gsk_test");
    }

    @Test
    void valuesFromOtherSourcesDoNotSatisfyTheGuard() {
        StandardEnvironment env = envWith(GROQ, RABBIT);
        // e.g. the GROQ_API_KEY / localhost fallbacks in application.yml
        env.getPropertySources().addFirst(new MapPropertySource("application.yml", Map.of(
                "spring.ai.openai.api-key", "from-yml",
                "spring.rabbitmq.addresses", "amqp://guest:guest@localhost:5672")));

        assertThatThrownBy(() -> new ParameterStoreGuard(env))
                .hasMessageContaining("/ContactNexus/ai/groq/api-key")
                .hasMessageContaining("/ContactNexus/ai/rabbitmq/addresses");
    }

    private void ssmHas(String path, Parameter... params) {
        when(ssm.getParametersByPath(argThat((GetParametersByPathRequest r) -> r != null && path.equals(r.path()))))
                .thenReturn(GetParametersByPathResponse.builder().parameters(Arrays.asList(params)).build());
    }

    private StandardEnvironment envWith(String... imports) {
        StandardEnvironment env = new StandardEnvironment();
        for (String context : imports) {
            ParameterStorePropertySource ps = new ParameterStorePropertySource(context, ssm);
            ps.init();
            env.getPropertySources().addLast(ps);
        }
        return env;
    }

    private static Parameter param(String name, String value) {
        return Parameter.builder().name(name).value(value).build();
    }
}
