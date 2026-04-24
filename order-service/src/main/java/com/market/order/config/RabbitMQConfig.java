package com.market.order.config;

import com.market.common.constant.RabbitMQConstants;
import org.springframework.amqp.core.*;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration
public class RabbitMQConfig {

    @Bean
    public DirectExchange seckillExchange() {
        return new DirectExchange(RabbitMQConstants.SECKILL_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange seckillDlxExchange() {
        return new DirectExchange(RabbitMQConstants.SECKILL_ORDER_DLX_EXCHANGE, true, false);
    }

    @Bean
    public Queue seckillOrderQueue() {
        return QueueBuilder.durable(RabbitMQConstants.SECKILL_ORDER_QUEUE)
                .withArgument("x-dead-letter-exchange", RabbitMQConstants.SECKILL_ORDER_DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", RabbitMQConstants.SECKILL_ORDER_DLX_ROUTING_KEY)
                .build();
    }

    @Bean
    public Queue seckillOrderDlxQueue() {
        return new Queue(RabbitMQConstants.SECKILL_ORDER_DLX_QUEUE, true);
    }

    @Bean
    public Binding seckillOrderBinding() {
        return BindingBuilder.bind(seckillOrderQueue())
                .to(seckillExchange())
                .with(RabbitMQConstants.SECKILL_ORDER_ROUTING_KEY);
    }

    @Bean
    public Binding seckillOrderDlxBinding() {
        return BindingBuilder.bind(seckillOrderDlxQueue())
                .to(seckillDlxExchange())
                .with(RabbitMQConstants.SECKILL_ORDER_DLX_ROUTING_KEY);
    }

    @Bean
    public DirectExchange orderCancelExchange() {
        return new DirectExchange(RabbitMQConstants.ORDER_CANCEL_EXCHANGE, true, false);
    }

    @Bean
    public Queue orderCancelQueue() {
        return QueueBuilder.durable(RabbitMQConstants.ORDER_CANCEL_QUEUE)
                .withArguments(Map.of(
                        "x-message-ttl", 1800000,
                        "x-dead-letter-exchange", RabbitMQConstants.SECKILL_ORDER_DLX_EXCHANGE,
                        "x-dead-letter-routing-key", "order.cancel.dead"
                ))
                .build();
    }

    @Bean
    public Binding orderCancelBinding() {
        return BindingBuilder.bind(orderCancelQueue())
                .to(orderCancelExchange())
                .with(RabbitMQConstants.ORDER_CANCEL_ROUTING_KEY);
    }

    // Dead letter queue for order cancel timeout
    @Bean
    public Queue orderCancelDeadQueue() {
        return new Queue("order.cancel.dead.queue", true);
    }

    @Bean
    public Binding orderCancelDeadBinding() {
        return BindingBuilder.bind(orderCancelDeadQueue())
                .to(seckillDlxExchange())
                .with("order.cancel.dead");
    }

    @Bean
    public Jackson2JsonMessageConverter messageConverter() {
        return new Jackson2JsonMessageConverter();
    }
}
