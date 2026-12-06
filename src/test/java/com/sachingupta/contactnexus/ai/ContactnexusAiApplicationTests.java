package com.sachingupta.contactnexus.ai;

import com.sachingupta.contactnexus.ai.config.GeminiEmbeddingModel;
import org.springframework.ai.embedding.EmbeddingModel;
import com.sachingupta.contactnexus.ai.service.ParameterStoreService;
import com.zaxxer.hikari.HikariDataSource;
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
 * Boots the context without AWS, a broker or a database: ParameterStoreService is
 * replaced by a stub before any config bean asks it for a value, the listener
 * containers don't start, and Flyway is off, so nothing connects anywhere.
 */
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        // No database here; the DataSources are built but never connect.
        "spring.flyway.enabled=false",
})
class ContactnexusAiApplicationTests {

    @TestBean
    ParameterStoreService parameterStore;

    static ParameterStoreService parameterStore() {
        ParameterStoreService stub = mock(ParameterStoreService.class);
        when(stub.getParameterValue("/ContactNexus/ai/groq/apiKey")).thenReturn("test-key");
        when(stub.getParameterValue("/ContactNexus/ai/gemini/apiKey")).thenReturn("test-key");
        when(stub.getParameterValue("/ContactNexus/ai/rabbitmq/addresses"))
                .thenReturn("amqp://guest:guest@localhost:5672");
        when(stub.getParameterValue("/ContactNexus/ai/database/url"))
                .thenReturn("jdbc:postgresql://localhost:5432/contact-nexus-ai");
        when(stub.getParameterValue("/ContactNexus/ai/database/directUrl"))
                .thenReturn("jdbc:postgresql://localhost:5432/contact-nexus-ai");
        when(stub.getParameterValue("/ContactNexus/ai/database/username")).thenReturn("test");
        when(stub.getParameterValue("/ContactNexus/ai/database/password")).thenReturn("test");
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
        assertThat(chatModel.getDefaultOptions().getModel()).isEqualTo("openai/gpt-oss-120b");
    }

    @Autowired
    EmbeddingModel embeddingModel;

    @Test
    void embeddingModelUsesGeminiDocumentSettings() {
        // GeminiEmbeddingModelTest checks these reach the request.
        assertThat(embeddingModel).isInstanceOfSatisfying(GeminiEmbeddingModel.class, m -> {
            assertThat(m.model()).isEqualTo("gemini-embedding-001");
            assertThat(m.dimensions()).isEqualTo(1024);
            assertThat(m.taskType()).isEqualTo("RETRIEVAL_DOCUMENT");
        });
    }

    @Autowired
    HikariDataSource dataSource;

    @Test
    void buildsDataSourceFromParameterStoreCredentials() {
        assertThat(dataSource.getJdbcUrl()).isEqualTo("jdbc:postgresql://localhost:5432/contact-nexus-ai");
        assertThat(dataSource.getUsername()).isEqualTo("test");
    }

    @Test
    void buildsRabbitConnectionFromParameterStoreUri() {
        assertThat(connectionFactory.getHost()).isEqualTo("localhost");
        assertThat(connectionFactory.getPort()).isEqualTo(5672);
    }
}
