package com.sachingupta.contactnexus.ai;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Boots the context without AWS or a broker: Parameter Store is switched off,
 * so the Groq key comes from the property below. RabbitMQ connects lazily, so
 * no broker is needed to start.
 */
@SpringBootTest(properties = {
        "spring.cloud.aws.parameterstore.enabled=false",
        "spring.ai.openai.api-key=test-key",
})
class ContactnexusAiApplicationTests {

    @Autowired
    Environment env;

    @Test
    void contextLoadsWithGroqAndRabbitConfig() {
        assertThat(env.getProperty("spring.ai.openai.base-url")).isEqualTo("https://api.groq.com/openai/v1");
        assertThat(env.getProperty("spring.ai.openai.chat.model")).isNotBlank();
        assertThat(env.getProperty("spring.rabbitmq.addresses")).startsWith("amqp");
    }
}
