package com.sachingupta.contactnexus.ai.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.sachingupta.contactnexus.ai.service.ParameterStoreService;

import javax.net.ssl.SSLContext;
import java.net.URI;

/**
 * RabbitMQ connection and topology for this service. The connection URI is read
 * from Parameter Store; listener retries and dead-lettering are in application.yml
 * (Boot's listener factory and RabbitTemplate still auto-configure on top of the
 * ConnectionFactory below).
 *
 * <pre>
 * contactnexus.events (topic) --contact.#-----> ai.contact-changes
 *                             --interaction.#-->        | rejected after retries
 *                                                       v
 * contactnexus.events.dlx (direct) ----------> ai.contact-changes.dlq
 * </pre>
 *
 * Declarations are idempotent: RabbitAdmin creates anything missing when the
 * first connection opens, and leaves existing objects alone if they match.
 * {@code contactnexus.events} is owned by ContactNexus-Service; it is declared
 * here too (same arguments) so this service can start on an empty broker.
 */
@Configuration
@EnableConfigurationProperties({MessagingProperties.class, RabbitMQProperties.class})
public class RabbitMQConfig {

    /**
     * Connection from the AMQP URI in Parameter Store.
     *
     * <p>{@code setUri("amqps://...")} enables TLS with the RabbitMQ client's
     * TrustEverythingTrustManager: encrypted, but any certificate is accepted. So for
     * amqps the URI is applied as plain amqp (host, credentials, vhost, explicit port)
     * and TLS is switched on here with the JVM's default trust store plus hostname
     * verification, so the broker's certificate is actually checked. With no explicit
     * port it uses 5671.
     */
    @Bean
    public ConnectionFactory connectionFactory(RabbitMQProperties rabbit, ParameterStoreService parameterStore)
            throws Exception {
        return new CachingConnectionFactory(rabbitConnectionFactory(parameterStore.getParameterValue(rabbit.uri())));
    }

    static com.rabbitmq.client.ConnectionFactory rabbitConnectionFactory(String uri) throws Exception {
        com.rabbitmq.client.ConnectionFactory factory = new com.rabbitmq.client.ConnectionFactory();
        URI parsed = URI.create(uri);
        if ("amqps".equalsIgnoreCase(parsed.getScheme())) {
            factory.setUri("amqp" + uri.substring("amqps".length()));
            if (parsed.getPort() == -1) {
                factory.setPort(com.rabbitmq.client.ConnectionFactory.DEFAULT_AMQP_OVER_SSL_PORT);
            }
            factory.useSslProtocol(SSLContext.getDefault());
            factory.enableHostnameVerification();
        } else {
            factory.setUri(uri);
        }
        return factory;
    }

    @Bean
    TopicExchange eventsExchange(MessagingProperties props) {
        return ExchangeBuilder.topicExchange(props.exchange()).durable(true).build();
    }

    @Bean
    DirectExchange deadLetterExchange(MessagingProperties props) {
        return ExchangeBuilder.directExchange(props.deadLetterExchange()).durable(true).build();
    }

    @Bean
    Queue contactChangesQueue(MessagingProperties props) {
        return QueueBuilder.durable(props.contactChangesQueue())
                .deadLetterExchange(props.deadLetterExchange())
                .deadLetterRoutingKey(props.contactChangesDlq())
                .build();
    }

    @Bean
    Queue contactChangesDlq(MessagingProperties props) {
        return QueueBuilder.durable(props.contactChangesDlq()).build();
    }

    /** One binding per routing key pattern (contact.#, interaction.#, ...). */
    @Bean
    Declarables contactChangesBindings(Queue contactChangesQueue, TopicExchange eventsExchange,
                                       MessagingProperties props) {
        return new Declarables(props.contactChangesRoutingKeys().stream()
                .map(key -> BindingBuilder.bind(contactChangesQueue).to(eventsExchange).with(key))
                .toList());
    }

    @Bean
    Binding contactChangesDlqBinding(Queue contactChangesDlq, DirectExchange deadLetterExchange,
                                     MessagingProperties props) {
        return BindingBuilder.bind(contactChangesDlq).to(deadLetterExchange).with(props.contactChangesDlq());
    }

    /** JSON payloads both ways; Boot wires this into RabbitTemplate and the listener factory. */
    @Bean
    MessageConverter jsonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }
}
