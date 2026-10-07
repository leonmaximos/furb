package br.edu.furb.mensageria.inventory.config;

import br.edu.furb.mensageria.contracts.RabbitTopology;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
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
    @Bean Queue inventoryQueue() { return QueueBuilder.durable(RabbitTopology.INVENTORY_QUEUE).deadLetterExchange(RabbitTopology.DEAD_LETTER_EXCHANGE).deadLetterRoutingKey(RabbitTopology.INVENTORY_DEAD_LETTER).build(); }
    @Bean Queue inventoryDlq() { return QueueBuilder.durable(RabbitTopology.INVENTORY_DLQ).build(); }
    @Bean Binding inventoryBinding() { return BindingBuilder.bind(inventoryQueue()).to(eventsExchange()).with(RabbitTopology.ORDER_CREATED); }
    @Bean Binding inventoryDlqBinding() { return BindingBuilder.bind(inventoryDlq()).to(deadLetterExchange()).with(RabbitTopology.INVENTORY_DEAD_LETTER); }

    @Bean
    Jackson2JsonMessageConverter messageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory,
                                  Jackson2JsonMessageConverter messageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(messageConverter);
        template.setMandatory(true);
        template.setConfirmCallback((correlation, ack, cause) ->
                System.out.printf("[inventory-service] publisher confirm correlationId=%s ack=%s reason=%s%n",
                        correlation == null ? "unknown" : correlation.getId(), ack, cause));
        template.setReturnsCallback(returned -> logReturnedMessage(returned));
        return template;
    }

    private void logReturnedMessage(ReturnedMessage returned) {
        System.out.printf("[inventory-service] returned message exchange=%s routingKey=%s replyCode=%s replyText=%s%n",
                returned.getExchange(), returned.getRoutingKey(), returned.getReplyCode(), returned.getReplyText());
    }
}
