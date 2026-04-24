package com.market.gateway.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.data.redis.core.ReactiveRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

@Slf4j
@Component
public class RateLimitFilter implements GlobalFilter, Ordered {

    private final ReactiveRedisTemplate<String, String> redisTemplate;

    @Value("${rate-limit.seckill-replenish-rate}")
    private int seckillReplenishRate;

    @Value("${rate-limit.seckill-burst-capacity}")
    private int seckillBurstCapacity;

    @Value("${rate-limit.default-replenish-rate}")
    private int defaultReplenishRate;

    @Value("${rate-limit.default-burst-capacity}")
    private int defaultBurstCapacity;

    // 令牌桶 Lua 脚本：原子性地检查并消耗令牌
    private static final String TOKEN_BUCKET_SCRIPT = """
            local key = KEYS[1]
            local tokens_key = key .. ".tokens"
            local timestamp_key = key .. ".ts"
            local rate = tonumber(ARGV[1])
            local capacity = tonumber(ARGV[2])
            local now = tonumber(ARGV[3])
            local requested = tonumber(ARGV[4])

            local fill_time = capacity / rate
            local ttl = math.floor(fill_time * 2)

            local last_tokens = tonumber(redis.call("get", tokens_key))
            if last_tokens == nil then
                last_tokens = capacity
            end

            local last_refreshed = tonumber(redis.call("get", timestamp_key))
            if last_refreshed == nil then
                last_refreshed = 0
            end

            local delta = math.max(0, now - last_refreshed)
            local filled_tokens = math.min(capacity, last_tokens + (delta * rate))
            local allowed = filled_tokens >= requested
            local new_tokens = filled_tokens

            if allowed then
                new_tokens = filled_tokens - requested
            end

            redis.call("setex", tokens_key, ttl, new_tokens)
            redis.call("setex", timestamp_key, ttl, now)

            return allowed and 1 or 0
            """;

    private final RedisScript<Long> rateLimitScript = RedisScript.of(TOKEN_BUCKET_SCRIPT, Long.class);

    public RateLimitFilter(ReactiveRedisTemplate<String, String> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        boolean isSeckill = path.contains("/seckill/");

        int replenishRate = isSeckill ? seckillReplenishRate : defaultReplenishRate;
        int burstCapacity = isSeckill ? seckillBurstCapacity : defaultBurstCapacity;

        String ip = getClientIp(exchange);
        String key = "rate_limit:" + path + ":" + ip;
        long nowSeconds = Instant.now().getEpochSecond();

        List<String> args = List.of(
                String.valueOf(replenishRate),
                String.valueOf(burstCapacity),
                String.valueOf(nowSeconds),
                "1"
        );
        return redisTemplate.execute(
                rateLimitScript,
                List.of(key),
                args
        ).next().flatMap(allowed -> {
            if (allowed != null && allowed == 1L) {
                return chain.filter(exchange);
            }
            return tooManyRequests(exchange);
        }).onErrorResume(e -> {
            log.warn("限流检查失败，放行请求: {}", e.getMessage());
            return chain.filter(exchange);
        });
    }

    private String getClientIp(ServerWebExchange exchange) {
        String xForwardedFor = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isEmpty()) {
            return xForwardedFor.split(",")[0].trim();
        }
        var remoteAddress = exchange.getRequest().getRemoteAddress();
        return remoteAddress != null ? remoteAddress.getAddress().getHostAddress() : "unknown";
    }

    private Mono<Void> tooManyRequests(ServerWebExchange exchange) {
        var response = exchange.getResponse();
        response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"code\":429,\"message\":\"请求过于频繁，请稍后再试\"}";
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return -99;
    }
}
