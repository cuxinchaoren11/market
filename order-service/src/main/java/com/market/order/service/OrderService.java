package com.market.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.market.common.constant.RabbitMQConstants;
import com.market.common.dto.SeckillOrderMessage;
import com.market.common.exception.ErrorCode;
import com.market.common.response.Result;
import com.market.order.entity.Order;
import com.market.order.mapper.OrderMapper;
import com.rabbitmq.client.Channel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderMapper orderMapper;
    private final RabbitTemplate rabbitTemplate;
    private final RestTemplate restTemplate;

    @Value("${service.seckill-url:http://seckill-service:8083}")
    private String seckillServiceUrl;

    @RabbitListener(queues = RabbitMQConstants.SECKILL_ORDER_QUEUE)
    public void createOrder(SeckillOrderMessage msg, Message message, Channel channel) throws Exception {
        long tag = message.getMessageProperties().getDeliveryTag();
        try {
            // Idempotency check: skip if order already exists
            Long count = orderMapper.selectCount(
                    new LambdaQueryWrapper<Order>().eq(Order::getOrderNo, msg.getOrderNo()));
            if (count > 0) {
                channel.basicAck(tag, false);
                return;
            }

            Order order = new Order();
            order.setOrderNo(msg.getOrderNo());
            order.setUserId(msg.getUserId());
            order.setProductId(msg.getProductId());
            order.setSeckillActivityId(msg.getActivityId());
            order.setAmount(msg.getSeckillPrice());
            order.setQuantity(msg.getQuantity());
            order.setStatus(0);
            order.setExpireAt(LocalDateTime.now().plusMinutes(30));
            order.setCreatedAt(LocalDateTime.now());
            order.setUpdatedAt(LocalDateTime.now());
            orderMapper.insert(order);

            // Send to TTL cancel queue for timeout handling
            rabbitTemplate.convertAndSend(
                    RabbitMQConstants.ORDER_CANCEL_EXCHANGE,
                    RabbitMQConstants.ORDER_CANCEL_ROUTING_KEY,
                    msg.getOrderNo());

            channel.basicAck(tag, false);
            log.info("Order created: {}", msg.getOrderNo());
        } catch (Exception e) {
            log.error("Failed to create order {}, nack", msg.getOrderNo(), e);
            channel.basicNack(tag, false, false);
        }
    }

    @RabbitListener(queues = "order.cancel.dead.queue")
    public void handleOrderTimeout(String orderNo, Message message, Channel channel) throws Exception {
        long tag = message.getMessageProperties().getDeliveryTag();
        try {
            int updated = orderMapper.cancelOrder(getOrderIdByOrderNo(orderNo));
            if (updated > 0) {
                log.info("Order {} timed out and cancelled", orderNo);
                restoreStock(orderNo);
            }
            channel.basicAck(tag, false);
        } catch (Exception e) {
            log.error("Failed to handle order timeout for {}", orderNo, e);
            channel.basicNack(tag, false, false);
        }
    }

    public Result<Order> queryOrder(String orderNo, Long userId) {
        Order order = orderMapper.selectOne(
                new LambdaQueryWrapper<Order>()
                        .eq(Order::getOrderNo, orderNo)
                        .eq(Order::getUserId, userId));
        if (order == null) {
            return Result.fail(ErrorCode.ORDER_NOT_EXIST);
        }
        return Result.ok(order);
    }

    @Transactional
    public Result<Void> payOrder(String orderNo, Long userId) {
        Order order = orderMapper.selectOne(
                new LambdaQueryWrapper<Order>()
                        .eq(Order::getOrderNo, orderNo)
                        .eq(Order::getUserId, userId));
        if (order == null) {
            return Result.fail(ErrorCode.ORDER_NOT_EXIST);
        }
        if (order.getStatus() == 2) {
            return Result.fail(ErrorCode.ORDER_STATUS_ERROR);
        }
        if (order.getStatus() == 1) {
            return Result.ok();
        }
        if (LocalDateTime.now().isAfter(order.getExpireAt())) {
            orderMapper.cancelOrder(order.getId());
            return Result.fail(ErrorCode.ORDER_STATUS_ERROR);
        }
        int rows = orderMapper.payOrder(orderNo);
        if (rows == 0) {
            return Result.fail(ErrorCode.ORDER_STATUS_ERROR);
        }
        return Result.ok();
    }

    private Long getOrderIdByOrderNo(String orderNo) {
        Order order = orderMapper.selectOne(
                new LambdaQueryWrapper<Order>().eq(Order::getOrderNo, orderNo));
        return order == null ? null : order.getId();
    }

    private void restoreStock(String orderNo) {
        Order order = orderMapper.selectOne(
                new LambdaQueryWrapper<Order>().eq(Order::getOrderNo, orderNo));
        if (order == null) return;
        try {
            restTemplate.postForObject(
                    seckillServiceUrl + "/seckill/restore-stock?activityId=" + order.getSeckillActivityId()
                            + "&quantity=" + order.getQuantity(),
                    null, String.class);
        } catch (Exception e) {
            log.error("Failed to restore stock for order {}", orderNo, e);
        }
    }
}
