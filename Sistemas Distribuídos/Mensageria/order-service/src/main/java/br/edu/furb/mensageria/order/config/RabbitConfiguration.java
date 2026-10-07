package br.edu.furb.mensageria.order.config;

import br.edu.furb.mensageria.contracts.RabbitTopology;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitConfiguration {
    @Bean
    TopicExchange eventsExchange() {
        return new TopicExchange(RabbitTopology.EVENTS_EXCHANGE, true, false);
    }

    @Bean
    TopicExchange deadLetterExchange() {
        return new TopicExchange(RabbitTopology.DEAD_LETTER_EXCHANGE, true, false);
    }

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
                System.out.printf("[order-service] publisher confirm correlationId=%s ack=%s reason=%s%n",
                        correlation == null ? "unknown" : correlation.getId(), ack, cause));
        template.setReturnsCallback(returned -> logReturnedMessage(returned));
        return template;
    }

    private void logReturnedMessage(ReturnedMessage returned) {
        System.out.printf("[order-service] returned message exchange=%s routingKey=%s replyCode=%s replyText=%s%n",
                returned.getExchange(), returned.getRoutingKey(), returned.getReplyCode(), returned.getReplyText());
    }
}
