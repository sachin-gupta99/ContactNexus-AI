package com.sachingupta.contactnexus.ai;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Declarables;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Boots the context without AWS or a broker: Parameter Store is switched off,
 * so the Groq key comes from the property below, and the listener containers
 * don't start, so nothing tries to reach RabbitMQ.
 */
@SpringBootTest(properties = {
        "spring.cloud.aws.parameterstore.enabled=false",
        "spring.ai.openai.api-key=test-key",
        "spring.rabbitmq.listener.simple.auto-startup=false",
})
class ContactnexusAiApplicationTests {

    @Autowired
    Environment env;

    @Autowired
    Declarables contactChangesBindings;

    @Test
    void bindsTheQueueToEveryConfiguredRoutingKey() {
        assertThat(contactChangesBindings.getDeclarablesByType(Binding.class))
                .extracting(Binding::getExchange, Binding::getDestination, Binding::getRoutingKey)
                .containsExactlyInAnyOrder(
                        tuple("contactnexus.events", "ai.contact-changes", "contact.#"),
                        tuple("contactnexus.events", "ai.contact-changes", "interaction.#"));
    }

    @Test
    void contextLoadsWithGroqAndRabbitConfig() {
        assertThat(env.getProperty("spring.ai.openai.base-url")).isEqualTo("https://api.groq.com/openai/v1");
        assertThat(env.getProperty("spring.ai.openai.chat.model")).isNotBlank();
        assertThat(env.getProperty("spring.rabbitmq.addresses")).startsWith("amqp");
    }
}
