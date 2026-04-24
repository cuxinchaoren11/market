package com.market.seckill.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.market.common.constant.RabbitMQConstants;
import com.market.common.constant.RedisKeyConstants;
import com.market.common.dto.SeckillOrderMessage;
import com.market.common.exception.BizException;
import com.market.common.exception.ErrorCode;
import com.market.proto.product.DeductStockRequest;
import com.market.proto.product.DeductStockResponse;
import com.market.proto.product.ProductGrpcServiceGrpc;
import com.market.seckill.entity.SeckillActivity;
import com.market.seckill.mapper.SeckillActivityMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scripting.support.ResourceScriptSource;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class SeckillService {

    private final SeckillActivityMapper seckillActivityMapper;
    private final StringRedisTemplate redisTemplate;
    private final RabbitTemplate rabbitTemplate;

    @GrpcClient("product-service")
    private ProductGrpcServiceGrpc.ProductGrpcServiceBlockingStub productGrpcStub;

    private DefaultRedisScript<Long> seckillScript;

    @PostConstruct
    public void init() {
        seckillScript = new DefaultRedisScript<>();
        seckillScript.setScriptSource(new ResourceScriptSource(
                new ClassPathResource("lua/seckill_deduct.lua")));
        seckillScript.setResultType(Long.class);
        loadAllActiveStock();
    }

    public List<SeckillActivity> listActivities() {
        return seckillActivityMapper.selectList(
                new LambdaQueryWrapper<SeckillActivity>()
                        .in(SeckillActivity::getStatus, 0, 1)
                        .orderByAsc(SeckillActivity::getStartTime));
    }

    public String doSeckill(Long activityId, Long userId) {
        // 1. 活动校验（先读 Redis，没有就读 DB）
        SeckillActivity activity = getActivity(activityId);
        validateActivity(activity);

        // 2. Lua 脚本原子扣减 Redis 库存 + 防重
        String stockKey = RedisKeyConstants.seckillStock(activityId);
        String userKey = RedisKeyConstants.seckillUser(activityId, userId);
        Long result = redisTemplate.execute(
                seckillScript,
                List.of(stockKey, userKey),
                String.valueOf(activity.getPerLimit())
        );

        if (result == null || result == 1L) {
            throw new BizException(ErrorCode.SECKILL_STOCK_EMPTY);
        }
        if (result == 2L) {
            throw new BizException(ErrorCode.SECKILL_REPEAT);
        }

        // 3. 发 MQ 消息异步创建订单
        String orderNo = generateOrderNo(userId);
        SeckillOrderMessage message = new SeckillOrderMessage();
        message.setActivityId(activityId);
        message.setProductId(activity.getProductId());
        message.setUserId(userId);
        message.setSeckillPrice(activity.getSeckillPrice());
        message.setQuantity(activity.getPerLimit());
        message.setOrderNo(orderNo);

        rabbitTemplate.convertAndSend(
                RabbitMQConstants.SECKILL_EXCHANGE,
                RabbitMQConstants.SECKILL_ORDER_ROUTING_KEY,
                message
        );

        log.info("秒杀成功: activityId={}, userId={}, orderNo={}", activityId, userId, orderNo);
        return orderNo;
    }

    private SeckillActivity getActivity(Long activityId) {
        SeckillActivity activity = seckillActivityMapper.selectById(activityId);
        if (activity == null) {
            throw new BizException(ErrorCode.SECKILL_NOT_EXIST);
        }
        return activity;
    }

    private void validateActivity(SeckillActivity activity) {
        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(activity.getStartTime())) {
            throw new BizException(ErrorCode.SECKILL_NOT_STARTED);
        }
        if (now.isAfter(activity.getEndTime()) || activity.getStatus() == 2) {
            throw new BizException(ErrorCode.SECKILL_ENDED);
        }
    }

    // 定时任务：将活动库存预加载到 Redis（每分钟检查一次待开始的活动）
    @Scheduled(fixedRate = 60000)
    public void loadAllActiveStock() {
        List<SeckillActivity> activities = seckillActivityMapper.selectList(
                new LambdaQueryWrapper<SeckillActivity>()
                        .in(SeckillActivity::getStatus, 0, 1));

        for (SeckillActivity activity : activities) {
            String stockKey = RedisKeyConstants.seckillStock(activity.getId());
            // 只有 Redis 中没有时才初始化，防止覆盖已被扣减的值
            redisTemplate.opsForValue().setIfAbsent(stockKey,
                    String.valueOf(activity.getAvailableStock()));
        }
    }

    // 库存回补：订单取消时由 order-service 调用
    public void restoreStock(Long activityId, int quantity) {
        String stockKey = RedisKeyConstants.seckillStock(activityId);
        redisTemplate.opsForValue().increment(stockKey, quantity);
        seckillActivityMapper.restoreDbStock(activityId, quantity);
        log.info("库存回补: activityId={}, quantity={}", activityId, quantity);
    }

    private String generateOrderNo(Long userId) {
        return System.currentTimeMillis() + "" + userId + UUID.randomUUID().toString().substring(0, 4);
    }
}
