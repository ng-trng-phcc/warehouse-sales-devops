package edu.devops.warehouse.common;

import org.aopalliance.intercept.MethodInterceptor;
import org.slf4j.MDC;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.amqp.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.UUID;

@Configuration
public class CommonMessagingConfig {
    public static final String EVENTS_EXCHANGE = "warehouse.sales.events";
    public static final String DLX_EXCHANGE = "warehouse.sales.dlx";
    public static final String REPORTING_QUEUE = "reporting.events";
    public static final String REPORTING_DLQ = "reporting.events.dlq";

    @Bean
    public TopicExchange eventsExchange() {
        return new TopicExchange(EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange dlxExchange() {
        return new DirectExchange(DLX_EXCHANGE, true, false);
    }

    @Bean
    public Queue reportingQueue() {
        return QueueBuilder.durable(REPORTING_QUEUE)
                .deadLetterExchange(DLX_EXCHANGE)
                .deadLetterRoutingKey(REPORTING_DLQ)
                .build();
    }

    @Bean
    public Queue reportingDlq() {
        return QueueBuilder.durable(REPORTING_DLQ).build();
    }

    @Bean
    public Binding reportingBinding() {
        return BindingBuilder.bind(reportingQueue()).to(eventsExchange()).with("inventory.*.v1");
    }

    @Bean
    public Binding reportingSalesBinding() {
        return BindingBuilder.bind(reportingQueue()).to(eventsExchange()).with("sales.order.confirmed.v1");
    }

    @Bean
    public Binding reportingDlqBinding() {
        return BindingBuilder.bind(reportingDlq()).to(dlxExchange()).with(REPORTING_DLQ);
    }

    @Bean
    public Jackson2JsonMessageConverter jackson2JsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory cf, Jackson2JsonMessageConverter converter) {
        RabbitTemplate template = new RabbitTemplate(cf);
        template.setMessageConverter(converter);
        return template;
    }

    @Bean
    public SmartInitializingSingleton correlationPublisher(RabbitTemplate rabbitTemplate) {
        return () -> rabbitTemplate.setBeforePublishPostProcessors(message -> {
            String correlationId = MDC.get(CorrelationFilter.MDC_KEY);
            if (correlationId != null && message.getMessageProperties().getHeaders().get(CorrelationFilter.MDC_KEY) == null) {
                message.getMessageProperties().setHeader(CorrelationFilter.MDC_KEY, correlationId);
            }
            return message;
        });
    }

    @Bean
    public SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(
            ConnectionFactory cf, SimpleRabbitListenerContainerFactoryConfigurer configurer) {
        var factory = new SimpleRabbitListenerContainerFactory();
        configurer.configure(factory, cf);
        factory.setMessageConverter(jackson2JsonMessageConverter());
        factory.setAdviceChain(correlationConsumerAdvice());
        factory.setDefaultRequeueRejected(false);
        return factory;
    }

    @Bean
    public MethodInterceptor correlationConsumerAdvice() {
        return invocation -> {
            org.springframework.amqp.core.Message message = null;
            for (Object arg : invocation.getArguments()) {
                if (arg instanceof org.springframework.amqp.core.Message m) { message = m; break; }
            }
            Object header = message == null ? null
                    : message.getMessageProperties().getHeaders().get(CorrelationFilter.MDC_KEY);
            String correlationId = header != null ? header.toString() : UUID.randomUUID().toString();
            MDC.put(CorrelationFilter.MDC_KEY, correlationId);
            try {
                return invocation.proceed();
            } finally {
                MDC.remove(CorrelationFilter.MDC_KEY);
            }
        };
    }
}
