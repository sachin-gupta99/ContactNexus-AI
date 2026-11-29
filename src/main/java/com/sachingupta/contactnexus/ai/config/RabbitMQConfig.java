package com.sachingupta.contactnexus.ai.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ topology for this service. The connection itself is Spring Boot's
 * auto-configuration, fed by {@code spring.rabbitmq.addresses} from Parameter
 * Store; listener retries and dead-lettering are in application.yml.
 *
 * <pre>
 * contactnexus.events (topic) --contact.#--> ai.contact-changes
 *                                                 | rejected after retries
 *                                                 v
 * contactnexus.events.dlx (direct) ---------> ai.contact-changes.dlq
 * </pre>
 *
 * Declarations are idempotent: RabbitAdmin creates anything missing when the
 * first connection opens, and leaves existing objects alone if they match.
 */
@Configuration
@EnableConfigurationProperties(MessagingProperties.class)
public class RabbitMQConfig {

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

    @Bean
    Binding contactChangesBinding(Queue contactChangesQueue, TopicExchange eventsExchange,
                                  MessagingProperties props) {
        return BindingBuilder.bind(contactChangesQueue).to(eventsExchange).with(props.contactChangesRoutingKey());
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
