package com.market.common.constant;

public class RedisKeyConstants {

    // 秒杀库存 key: seckill:stock:{activityId}
    public static final String SECKILL_STOCK_KEY = "seckill:stock:";

    // 用户参与记录 key: seckill:user:{activityId}:{userId}
    public static final String SECKILL_USER_KEY = "seckill:user:";

    // 活动信息缓存 key: seckill:activity:{activityId}
    public static final String SECKILL_ACTIVITY_KEY = "seckill:activity:";

    // 商品缓存 key: product:{productId}
    public static final String PRODUCT_KEY = "product:";

    // 网关限流 key: rate_limit:{path}:{ip}
    public static final String RATE_LIMIT_KEY = "rate_limit:";

    public static String seckillStock(Long activityId) {
        return SECKILL_STOCK_KEY + activityId;
    }

    public static String seckillUser(Long activityId, Long userId) {
        return SECKILL_USER_KEY + activityId + ":" + userId;
    }

    public static String seckillActivity(Long activityId) {
        return SECKILL_ACTIVITY_KEY + activityId;
    }

    public static String product(Long productId) {
        return PRODUCT_KEY + productId;
    }

    private RedisKeyConstants() {}
}
