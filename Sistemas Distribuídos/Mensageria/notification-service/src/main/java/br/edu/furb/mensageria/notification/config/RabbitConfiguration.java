package br.edu.furb.mensageria.notification.config;

import br.edu.furb.mensageria.contracts.RabbitTopology;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitConfiguration {
    @Bean
    ObjectMapper objectMapper() {
        return new ObjectMapper().findAndRegisterModules();
    }

    @Bean TopicExchange eventsExchange() { return new TopicExchange(RabbitTopology.EVENTS_EXCHANGE, true, false); }
    @Bean TopicExchange deadLetterExchange() { return new TopicExchange(RabbitTopology.DEAD_LETTER_EXCHANGE, true, false); }
    @Bean Queue notificationQueue() { return QueueBuilder.durable(RabbitTopology.NOTIFICATION_QUEUE).deadLetterExchange(RabbitTopology.DEAD_LETTER_EXCHANGE).deadLetterRoutingKey(RabbitTopology.NOTIFICATION_DEAD_LETTER).build(); }
    @Bean Queue notificationDlq() { return QueueBuilder.durable(RabbitTopology.NOTIFICATION_DLQ).build(); }
    @Bean Binding paymentCompletedBinding() { return BindingBuilder.bind(notificationQueue()).to(eventsExchange()).with(RabbitTopology.PAYMENT_COMPLETED); }
    @Bean Binding paymentFailedBinding() { return BindingBuilder.bind(notificationQueue()).to(eventsExchange()).with(RabbitTopology.PAYMENT_FAILED); }
    @Bean Binding inventoryReservedBinding() { return BindingBuilder.bind(notificationQueue()).to(eventsExchange()).with(RabbitTopology.INVENTORY_RESERVED); }
    @Bean Binding inventoryRejectedBinding() { return BindingBuilder.bind(notificationQueue()).to(eventsExchange()).with(RabbitTopology.INVENTORY_REJECTED); }
    @Bean Binding notificationDlqBinding() { return BindingBuilder.bind(notificationDlq()).to(deadLetterExchange()).with(RabbitTopology.NOTIFICATION_DEAD_LETTER); }
}
