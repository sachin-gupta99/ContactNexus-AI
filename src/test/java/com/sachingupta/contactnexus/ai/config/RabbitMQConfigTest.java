package com.sachingupta.contactnexus.ai.config;

import com.rabbitmq.client.ConnectionFactory;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RabbitMQConfigTest {

    @Test
    void amqpsUriUsesTls() throws Exception {
        ConnectionFactory factory = RabbitMQConfig.rabbitConnectionFactory("amqps://user:pass@broker.example.com/vhost");

        assertThat(factory.isSSL()).isTrue();
        assertThat(factory.getHost()).isEqualTo("broker.example.com");
        assertThat(factory.getPort()).isEqualTo(5671);
        assertThat(factory.getUsername()).isEqualTo("user");
        assertThat(factory.getVirtualHost()).isEqualTo("vhost");
    }

    @Test
    void amqpsUriKeepsAnExplicitPort() throws Exception {
        assertThat(RabbitMQConfig.rabbitConnectionFactory("amqps://u:p@broker.example.com:5999/v").getPort())
                .isEqualTo(5999);
    }

    @Test
    void amqpUriStaysPlain() throws Exception {
        ConnectionFactory factory = RabbitMQConfig.rabbitConnectionFactory("amqp://guest:guest@localhost:5672");

        assertThat(factory.isSSL()).isFalse();
        assertThat(factory.getPort()).isEqualTo(5672);
    }
}
