package com.sachingupta.contactnexus.ai;

import com.sachingupta.contactnexus.ai.service.ParameterStoreService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.convention.TestBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Boots the context without AWS or a broker: ParameterStoreService is replaced
 * by a stub before any config bean asks it for a value, and the listener
 * containers don't start, so nothing tries to reach RabbitMQ.
 */
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.auto-startup=false")
class ContactnexusAiApplicationTests {

    @TestBean
    ParameterStoreService parameterStore;

    static ParameterStoreService parameterStore() {
        ParameterStoreService stub = mock(ParameterStoreService.class);
        when(stub.getParameterValue("/ContactNexus/ai/groq/apiKey")).thenReturn("test-key");
        when(stub.getParameterValue("/ContactNexus/ai/rabbitmq/addresses"))
                .thenReturn("amqp://guest:guest@localhost:5672");
        return stub;
    }

    @Autowired
    Declarables contactChangesBindings;

    @Autowired
    ChatModel chatModel;

    @Autowired
    ConnectionFactory connectionFactory;

    @Test
    void bindsTheQueueToEveryConfiguredRoutingKey() {
        assertThat(contactChangesBindings.getDeclarablesByType(Binding.class))
                .extracting(Binding::getExchange, Binding::getDestination, Binding::getRoutingKey)
                .containsExactlyInAnyOrder(
                        tuple("contactnexus.events", "ai.contact-changes", "contact.#"),
                        tuple("contactnexus.events", "ai.contact-changes", "interaction.#"));
    }

    @Test
    void buildsGroqChatModelFromParameterStoreKey() {
        assertThat(chatModel).isInstanceOf(OpenAiChatModel.class);
        assertThat(chatModel.getDefaultOptions().getModel()).isEqualTo("llama-3.3-70b-versatile");
    }

    @Test
    void buildsRabbitConnectionFromParameterStoreUri() {
        assertThat(connectionFactory.getHost()).isEqualTo("localhost");
        assertThat(connectionFactory.getPort()).isEqualTo(5672);
    }
}
