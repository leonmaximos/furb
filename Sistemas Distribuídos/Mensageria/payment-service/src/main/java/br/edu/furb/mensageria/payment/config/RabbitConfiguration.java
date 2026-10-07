package br.edu.furb.mensageria.payment.config;

import br.edu.furb.mensageria.contracts.RabbitTopology;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.retry.RejectAndDontRequeueRecoverer;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.interceptor.RetryOperationsInterceptor;

@Configuration
public class RabbitConfiguration {
    @Bean
    ObjectMapper objectMapper() {
        return new ObjectMapper().findAndRegisterModules();
    }

    @Bean TopicExchange eventsExchange() { return new TopicExchange(RabbitTopology.EVENTS_EXCHANGE, true, false); }
    @Bean TopicExchange deadLetterExchange() { return new TopicExchange(RabbitTopology.DEAD_LETTER_EXCHANGE, true, false); }

    @Bean
    Queue paymentQueue() {
        return QueueBuilder.durable(RabbitTopology.PAYMENT_QUEUE)
                .deadLetterExchange(RabbitTopology.DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(RabbitTopology.PAYMENT_DEAD_LETTER).build();
    }

    @Bean Queue paymentDlq() { return QueueBuilder.durable(RabbitTopology.PAYMENT_DLQ).build(); }
    @Bean Binding paymentBinding() { return BindingBuilder.bind(paymentQueue()).to(eventsExchange()).with(RabbitTopology.ORDER_CREATED); }
    @Bean Binding paymentDlqBinding() { return BindingBuilder.bind(paymentDlq()).to(deadLetterExchange()).with(RabbitTopology.PAYMENT_DEAD_LETTER); }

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
                System.out.printf("[payment-service] publisher confirm correlationId=%s ack=%s reason=%s%n",
                        correlation == null ? "unknown" : correlation.getId(), ack, cause));
        template.setReturnsCallback(returned -> logReturnedMessage(returned));
        return template;
    }

    private void logReturnedMessage(ReturnedMessage returned) {
        System.out.printf("[payment-service] returned message exchange=%s routingKey=%s replyCode=%s replyText=%s%n",
                returned.getExchange(), returned.getRoutingKey(), returned.getReplyCode(), returned.getReplyText());
    }

    @Bean
    MessageRecoverer paymentRecoverer() {
        RejectAndDontRequeueRecoverer delegate = new RejectAndDontRequeueRecoverer();
        return (message, cause) -> {
            System.out.printf("[payment-service] definitive failure; rejecting message to payment.dlq deliveryTag=%s reason=%s%n",
                    message.getMessageProperties().getDeliveryTag(), cause.getClass().getSimpleName());
            delegate.recover(message, cause);
        };
    }

    @Bean
    RetryOperationsInterceptor paymentRetryInterceptor(MessageRecoverer paymentRecoverer) {
        return RetryInterceptorBuilder.stateless()
                .maxAttempts(3)
                .backOffOptions(1000L, 2.0, 3000L)
                .recoverer(paymentRecoverer)
                .build();
    }

    @Bean
    SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(
            ConnectionFactory connectionFactory,
            RetryOperationsInterceptor paymentRetryInterceptor) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setAdviceChain(paymentRetryInterceptor);
        factory.setDefaultRequeueRejected(false);
        return factory;
    }
}
