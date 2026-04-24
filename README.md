# 🛒 Market 秒杀电商平台 — 项目文档

> 基于 Spring Cloud 微服务架构的高并发秒杀电商后端，支持每秒数百并发秒杀请求，具备完整的订单生命周期管理。

---

## 目录

1. [项目架构](#1-项目架构)
2. [模块说明](#2-模块说明)
3. [数据库设计](#3-数据库设计)
4. [核心流程详解](#4-核心流程详解)
   - [4.1 用户注册 / 登录](#41-用户注册--登录)
   - [4.2 秒杀完整流程](#42-秒杀完整流程)
   - [4.3 订单超时取消流程](#43-订单超时取消流程)
   - [4.4 主动支付流程](#44-主动支付流程)
5. [关键技术实现](#5-关键技术实现)
   - [5.1 Redis Lua 原子扣库存](#51-redis-lua-原子扣库存)
   - [5.2 RabbitMQ 异步下单 + 死信队列](#52-rabbitmq-异步下单--死信队列)
   - [5.3 gRPC 服务间调用](#53-grpc-服务间调用)
   - [5.4 JWT 鉴权 + 网关透传](#54-jwt-鉴权--网关透传)
   - [5.5 令牌桶限流（Redis Lua）](#55-令牌桶限流redis-lua)
6. [操作手册](#6-操作手册)
   - [6.1 启动项目](#61-启动项目)
   - [6.2 API 使用指南](#62-api-使用指南)
   - [6.3 完整场景演示（curl）](#63-完整场景演示curl)
7. [常见问题排查](#7-常见问题排查)

---

## 1. 项目架构

```
                        ┌─────────────────────────────────┐
                        │        客户端 (浏览器/App)         │
                        └──────────────┬──────────────────┘
                                       │ HTTP :18080
                        ┌──────────────▼──────────────────┐
                        │   Spring Cloud Gateway (8080)    │
                        │  ┌────────────┐ ┌────────────┐  │
                        │  │JwtAuthFilter│ │RateLimitFil│  │
                        │  │  (鉴权)     │ │ter(令牌桶)  │  │
                        │  └────────────┘ └────────────┘  │
                        └─────┬──────┬──────┬──────┬──────┘
                              │      │      │      │
               ┌──────────────┘      │      │      └───────────────┐
               │  /api/user/**       │      │  /api/order/**        │
               ▼                     │      │                       ▼
   ┌───────────────────┐             │      │       ┌───────────────────────┐
   │  user-service      │             │      │       │   order-service        │
   │  (8081)            │             │      │       │   (8084)               │
   │  - 注册/登录        │             │      │       │   - 查询订单            │
   │  - JWT 签发        │             │      │       │   - 支付订单            │
   │  - Spring Security │             │      │       │   - MQ 消费(创建订单)   │
   └───────────────────┘             │      │       └───────────────────────┘
                          /api/product/**  /api/seckill/**
                               ▼                  ▼
               ┌───────────────────┐   ┌────────────────────────┐
               │  product-service   │   │   seckill-service       │
               │  (8082)            │◄──│   (8083)                │
               │  - 商品列表/详情   │gRPC│   - 活动列表            │
               │  - gRPC 扣减库存  │   │   - 秒杀下单(Lua脚本)   │
               └───────────────────┘   │   - 库存预热(定时任务)  │
                                        └────────────────────────┘
                                                   │ 发布 MQ 消息
                        ┌──────────────────────────▼──────┐
                        │           RabbitMQ               │
                        │  seckill.order.queue  (创建订单) │
                        │  order.cancel.queue   (TTL 30min)│
                        │  order.cancel.dead.queue (超时)  │
                        └──────────────────────────────────┘

              基础设施：
              ┌──────────────┐  ┌──────────────┐  ┌──────────────┐
              │  MySQL 8.0   │  │  Redis 7      │  │  RabbitMQ 3  │
              │  (数据持久化) │  │  (库存/限流)  │  │  (异步消息)  │
              └──────────────┘  └──────────────┘  └──────────────┘
```

### 技术栈概览

| 层次       | 技术                                     |
|----------|----------------------------------------|
| 微服务框架  | Spring Boot 3.x, Spring Cloud Gateway  |
| ORM       | MyBatis-Plus                           |
| 缓存      | Redis 7 (StringRedisTemplate)          |
| 消息队列   | RabbitMQ 3 (AMQP, JSON 序列化)         |
| 服务间通信  | gRPC (grpc-spring-boot-starter)        |
| 鉴权      | JWT (jjwt 0.12), Spring Security       |
| 容器编排   | Docker Compose                         |
| 数据库     | MySQL 8.0, MyBatis-Plus                |

---

## 2. 模块说明

项目为 Maven 多模块结构，根 pom 管理所有子模块依赖版本。

```
market/
├── common/            # 公共库：常量、DTO、异常、统一响应
├── gateway/           # API 网关：路由、JWT 鉴权、限流
├── user-service/      # 用户服务：注册、登录、JWT 签发
├── product-service/   # 商品服务：商品 CRUD、gRPC 扣库存
├── seckill-service/   # 秒杀服务：活动管理、Redis 秒杀、MQ 发布
├── order-service/     # 订单服务：MQ 消费建单、查询、支付、超时取消
└── init-sql/          # 数据库初始化脚本
```

### common 模块

提供所有服务共用的基础类：

- **`Result<T>`** — 统一响应体 `{code, message, data}`
- **`BizException` + `ErrorCode`** — 业务异常枚举（1xxx 用户、2xxx 商品、3xxx 秒杀、4xxx 订单）
- **`RabbitMQConstants`** — 所有 Exchange / Queue / RoutingKey 字符串常量
- **`RedisKeyConstants`** — Redis Key 格式：`seckill:stock:{id}`、`seckill:user:{id}:{userId}`
- **`SeckillOrderMessage`** — RabbitMQ 消息 DTO（activityId、productId、userId、seckillPrice、quantity、orderNo）

---

## 3. 数据库设计

### users（用户表）

| 字段        | 类型           | 说明             |
|-----------|--------------|----------------|
| id        | BIGINT PK    | 用户ID（自增）       |
| username  | VARCHAR(50)  | 用户名（唯一）        |
| password  | VARCHAR(100) | BCrypt 加密密码    |
| phone     | VARCHAR(20)  | 手机号            |
| created_at | DATETIME    | 创建时间           |

### products（商品表）

| 字段          | 类型            | 说明              |
|-------------|---------------|-----------------|
| id          | BIGINT PK     | 商品ID            |
| name        | VARCHAR(200)  | 商品名称            |
| price       | DECIMAL(10,2) | 原价              |
| stock       | INT           | 库存              |
| status      | TINYINT       | 1=上架 0=下架       |

### seckill_activities（秒杀活动表）

| 字段              | 类型            | 说明              |
|-----------------|---------------|-----------------|
| id              | BIGINT PK     | 活动ID            |
| product_id      | BIGINT        | 关联商品            |
| seckill_price   | DECIMAL(10,2) | 秒杀价             |
| total_stock     | INT           | 活动总库存           |
| available_stock | INT           | 剩余库存（扣减来源）      |
| per_limit       | INT           | 每人限购数           |
| start_time      | DATETIME      | 开始时间            |
| end_time        | DATETIME      | 结束时间            |
| status          | TINYINT       | 0=待开始 1=进行中 2=结束 |

### orders（订单表）

| 字段                   | 类型            | 说明                   |
|----------------------|---------------|----------------------|
| id                   | BIGINT PK     | 订单ID                 |
| order_no             | VARCHAR(64)   | 订单号（唯一）              |
| user_id              | BIGINT        | 下单用户                 |
| product_id           | BIGINT        | 商品                   |
| product_name         | VARCHAR(200)  | 商品名称快照               |
| seckill_activity_id  | BIGINT        | 活动ID                 |
| amount               | DECIMAL(10,2) | 支付金额                 |
| quantity             | INT           | 购买数量                 |
| status               | TINYINT       | 0=待支付 1=已支付 2=已取消   |
| expire_at            | DATETIME      | 支付截止时间（下单+30分钟）      |

---

## 4. 核心流程详解

### 4.1 用户注册 / 登录

```
用户                 Gateway                  user-service              MySQL/Redis
 │                     │                          │                         │
 │──POST /api/user/register──►│                  │                         │
 │                     │──路由转发──────────────►│                         │
 │                     │    (StripPrefix=1)        │──BCrypt 加密密码────►│
 │                     │                          │──INSERT users──────────►│
 │                     │◄─────────────────────────│◄────────────────────────│
 │◄─── {code:200} ─────│                          │                         │
 │                     │                          │                         │
 │──POST /api/user/login──────►│                  │                         │
 │                     │──路由转发──────────────►│                         │
 │                     │    (白名单，跳过JWT验证)   │──SELECT users──────────►│
 │                     │                          │──BCrypt.matches()       │
 │                     │                          │──生成 JWT Token         │
 │◄─── {token, userId} ────────────────────────────│                         │
```

**实现要点：**
- 密码使用 `BCryptPasswordEncoder` 存储，不可逆
- JWT Payload 包含 `userId` 和 `username`，有效期可配置（`jwt.expiration`）
- 登录/注册路径在网关白名单中，**不需要 Token**

---

### 4.2 秒杀完整流程

这是整个项目最核心的流程，涉及 5 个组件。

```
用户           Gateway           seckill-service      Redis          product-service    RabbitMQ       order-service       MySQL
 │               │                    │                 │                  │               │                │               │
 │─POST /api/seckill/do/{id}─►│       │                 │                  │               │                │               │
 │               │─JWT验证─────►│      │                 │                  │               │                │               │
 │               │  解析userId   │      │                 │                  │               │                │               │
 │               │─注入X-User-Id─►│     │                 │                  │               │                │               │
 │               │               │─①校验活动（DB查询）    │                  │               │                │               │
 │               │               │─②执行 Lua 脚本──────►│                  │               │                │               │
 │               │               │  原子检查库存+防重     │                  │               │                │               │
 │               │               │◄──返回 0(成功)────────│                  │               │                │               │
 │               │               │─③gRPC 扣减 DB 库存──────────────────────►│               │                │               │
 │               │               │◄─────────────────────────────────────────│               │                │               │
 │               │               │─④发布 SeckillOrderMessage─────────────────────────────►│               │               │
 │◄─{orderNo}─────────────────────│                 │                  │               │                │               │
 │               │               │                 │                  │               │─⑤消费消息────►│               │
 │               │               │                 │                  │               │    幂等检查     │─INSERT orders►│
 │               │               │                 │                  │               │                │─发到取消队列──►│(TTL 30min)
```

**步骤详细说明：**

**① 活动校验**
```java
// SeckillService.doSeckill()
SeckillActivity activity = getActivity(activityId);
validateActivity(activity); // 检查时间窗口和状态
```

**② Redis Lua 原子操作** — 防超卖核心
```lua
-- seckill_deduct.lua
local participated = redis.call('EXISTS', user_key)
if participated == 1 then return 2 end  -- 重复购买

local stock = tonumber(redis.call('GET', stock_key))
if stock == nil or stock < quantity then return 1 end  -- 库存不足

redis.call('DECRBY', stock_key, quantity)
redis.call('SETEX', user_key, 2592000, 1)  -- 记录用户，30天过期
return 0  -- 成功
```

**③ gRPC 扣减 DB 库存**
```java
// seckill-service 调用 product-service 的 gRPC 接口
DeductStockRequest req = DeductStockRequest.newBuilder()
    .setProductId(activity.getProductId())
    .setQuantity(...)
    .build();
productGrpcStub.deductStock(req);
```

**④ 发布 MQ 消息**（立即返回 orderNo 给用户，不等待订单创建）
```java
rabbitTemplate.convertAndSend(
    SECKILL_EXCHANGE, SECKILL_ORDER_ROUTING_KEY, message);
```

**⑤ 异步消费建单**（order-service 在后台完成）
```java
@RabbitListener(queues = SECKILL_ORDER_QUEUE)
public void createOrder(SeckillOrderMessage msg, Message message, Channel channel) {
    // 幂等检查：orderNo 已存在则直接 ACK
    // 插入 orders 表
    // 发送 orderNo 到 TTL 取消队列（30分钟超时）
}
```

---

### 4.3 订单超时取消流程

RabbitMQ 延迟消息（TTL + 死信队列）实现 30 分钟超时自动取消。

```
order-service(建单时)          RabbitMQ                    order-service(超时处理)
        │                         │                                  │
        │─发 orderNo 到─────────►│                                  │
        │  order.cancel.queue     │ (TTL=1800000ms=30分钟)           │
        │                         │                                  │
        │                         │  [30分钟后消息过期]               │
        │                         │─转发到 order.cancel.dead.queue──►│
        │                         │                                  │─查询订单状态
        │                         │                                  │─若仍为待支付 → UPDATE status=2
        │                         │                                  │─调用 seckill-service/restore-stock
        │                         │                                  │  Redis 库存 +quantity
        │                         │                                  │  DB available_stock +quantity
```

**消息流转路径：**
1. `order.cancel.exchange` → `order.cancel.queue`（带 `x-message-ttl=1800000`）
2. 消息过期后由 RabbitMQ 自动路由到死信交换机 `seckill.order.dlx.exchange`
3. 死信交换机路由到 `order.cancel.dead.queue`
4. order-service 监听 `order.cancel.dead.queue`，执行取消 + 回补库存

---

### 4.4 主动支付流程

```
用户                Gateway              order-service           MySQL
 │                     │                     │                     │
 │─POST /api/order/{orderNo}/pay─►│          │                     │
 │                     │─JWT鉴权──►│         │                     │
 │                     │─注入X-User-Id─────►│                     │
 │                     │                     │─查询订单(orderNo+userId)►│
 │                     │                     │─检查 status==0      │
 │                     │                     │─检查 expire_at 未超时│
 │                     │                     │─UPDATE status=1────►│
 │◄──── {code:200} ────────────────────────────│                     │
```

---

## 5. 关键技术实现

### 5.1 Redis Lua 原子扣库存

**问题背景：** 秒杀场景下，"检查库存 → 扣减库存"是两步操作，在高并发下会产生竞态条件导致超卖。

**解决方案：** 将两步操作封装在一个 Lua 脚本中，Redis 保证脚本原子执行。

```lua
-- 文件：seckill-service/src/main/resources/lua/seckill_deduct.lua
-- KEYS[1]: seckill:stock:{activityId}
-- KEYS[2]: seckill:user:{activityId}:{userId}
-- ARGV[1]: 购买数量

local participated = redis.call('EXISTS', user_key)
if participated == 1 then return 2 end   -- 已参与

local stock = tonumber(redis.call('GET', stock_key))
if stock == nil or stock < quantity then return 1 end  -- 库存不足

redis.call('DECRBY', stock_key, quantity)
redis.call('SETEX', user_key, 2592000, 1)  -- 防重标记，30天TTL
return 0  -- 成功
```

**Java 调用方：**
```java
Long result = redisTemplate.execute(seckillScript,
    List.of(stockKey, userKey),
    String.valueOf(activity.getPerLimit()));
// 0=成功, 1=库存不足, 2=重复购买
```

**库存预热：** seckill-service 启动时 + 每分钟定时将 DB 库存同步到 Redis（`setIfAbsent` 防止覆盖已扣减值）：
```java
@Scheduled(fixedRate = 60000)
public void loadAllActiveStock() {
    // 只有 Redis 中没有对应 key 时才初始化
    redisTemplate.opsForValue().setIfAbsent(stockKey, String.valueOf(activity.getAvailableStock()));
}
```

---

### 5.2 RabbitMQ 异步下单 + 死信队列

**为什么异步？** 秒杀接口响应时间要求极低，DB 写入不应阻塞在秒杀链路上，通过 MQ 解耦。

**Exchange / Queue 拓扑图：**

```
seckill.exchange ──(seckill.order)──► seckill.order.queue
                                              │ 死信(nack/reject)
                                              ▼
                             seckill.order.dlx.exchange ──► seckill.order.dlx.queue

order.cancel.exchange ──(order.cancel)──► order.cancel.queue [TTL=30min]
                                                   │ 消息过期
                                                   ▼
                             seckill.order.dlx.exchange ──(order.cancel.dead)──► order.cancel.dead.queue
```

**JSON 序列化配置（Spring AMQP 3.x 默认禁止 Java 反序列化）：**

两个服务都需要声明 `Jackson2JsonMessageConverter` Bean：
```java
@Bean
public Jackson2JsonMessageConverter messageConverter() {
    return new Jackson2JsonMessageConverter();
}
```

**消费者幂等处理：**
```java
// 以 orderNo 为唯一键，重复投递时直接 ACK 跳过
Long count = orderMapper.selectCount(
    new LambdaQueryWrapper<Order>().eq(Order::getOrderNo, msg.getOrderNo()));
if (count > 0) {
    channel.basicAck(tag, false);
    return;
}
```

---

### 5.3 gRPC 服务间调用

seckill-service 通过 gRPC 调用 product-service 扣减数据库商品库存，比 HTTP REST 延迟更低、接口契约更严格。

**Proto 定义（product.proto）：**
```protobuf
service ProductGrpcService {
  rpc GetProduct(GetProductRequest) returns (ProductResponse);
  rpc DeductStock(DeductStockRequest) returns (DeductStockResponse);
}
```

**服务端（product-service）：**
```java
@GrpcService
public class ProductGrpcServiceImpl extends ProductGrpcServiceGrpc.ProductGrpcServiceImplBase {
    @Override
    public void deductStock(DeductStockRequest request, StreamObserver<DeductStockResponse> observer) {
        boolean success = productService.deductStock(request.getProductId(), request.getQuantity());
        observer.onNext(DeductStockResponse.newBuilder().setSuccess(success).build());
        observer.onCompleted();
    }
}
```

**客户端（seckill-service）：**
```java
@GrpcClient("product-service")
private ProductGrpcServiceGrpc.ProductGrpcServiceBlockingStub productGrpcStub;

// Docker Compose 中配置地址：
// GRPC_CLIENT_PRODUCT_SERVICE_ADDRESS: static://product-service:9082
```

---

### 5.4 JWT 鉴权 + 网关透传

**网关全局过滤器 JwtAuthFilter（order=-100，最先执行）：**

```java
// 白名单路径直接放行
private static final List<String> WHITE_LIST = List.of(
    "/user/register", "/user/login", "/product/list", "/product/detail"
);

// 其他请求验证 Bearer Token
Claims claims = Jwts.parser().verifyWith(key).build()
    .parseSignedClaims(token).getPayload();

// 将用户信息注入下游请求头，下游服务从 Header 读取
ServerHttpRequest mutatedRequest = exchange.getRequest().mutate()
    .header("X-User-Id", String.valueOf(userId))
    .header("X-Username", username)
    .build();
```

**下游服务读取：**
```java
@GetMapping("/profile")
public Result<User> profile(@RequestHeader("X-User-Id") Long userId) { ... }

@GetMapping("/{orderNo}")
public Result<Order> queryOrder(@PathVariable String orderNo,
                                @RequestHeader("X-User-Id") Long userId) { ... }
```

**JWT 签发（user-service）：**
```java
String token = Jwts.builder()
    .subject(user.getUsername())
    .claim("userId", user.getId())
    .expiration(new Date(System.currentTimeMillis() + jwtExpiration * 1000))
    .signWith(Keys.hmacShaKeyFor(jwtSecret.getBytes()))
    .compact();
```

---

### 5.5 令牌桶限流（Redis Lua）

网关的 `RateLimitFilter`（order=-99，JWT 验证后执行）基于 Redis 实现令牌桶算法，**按 IP + 路径** 维度限流。

**限流规则（application.yml）：**
```yaml
rate-limit:
  seckill-replenish-rate: 100    # 秒杀接口：100 令牌/秒
  seckill-burst-capacity: 200    # 最大突发 200
  default-replenish-rate: 500    # 普通接口：500 令牌/秒
  default-burst-capacity: 1000
```

**Lua 脚本核心逻辑：**
```lua
-- 计算自上次请求以来补充的令牌数
local delta = math.max(0, now - last_refreshed)
local filled_tokens = math.min(capacity, last_tokens + (delta * rate))

-- 是否有足够令牌
local allowed = filled_tokens >= requested
if allowed then
    new_tokens = filled_tokens - requested  -- 消耗令牌
end
-- 返回 1=允许, 0=拒绝
```

超限时返回 HTTP 429：
```json
{"code": 429, "message": "请求过于频繁，请稍后再试"}
```

---

## 6. 操作手册

### 6.1 启动项目

**前置要求：**
- Docker Desktop 已安装并运行
- 端口 18080 未被占用

**一键启动：**
```bash
cd c:/Users/28608/Desktop/market
docker compose up -d
```

**查看所有服务状态：**
```bash
docker compose ps
```

预期输出（所有服务 Status 为 running）：
```
NAME                     STATUS
market-mysql             running (healthy)
market-redis             running (healthy)
market-rabbitmq          running (healthy)
market-user-service      running
market-product-service   running
market-seckill-service   running
market-order-service     running
market-gateway           running
```

**查看某服务日志：**
```bash
docker logs market-seckill-service -f
docker logs market-order-service -f
```

**停止项目：**
```bash
docker compose down
```

**重新构建并启动（代码修改后）：**
```bash
docker compose up -d --build
```

**RabbitMQ 管理界面：**
- 地址：http://localhost:15672
- 账号：admin / admin123

---

### 6.2 API 使用指南

所有 API 通过网关访问，基础地址：`http://localhost:18080`

#### 用户接口（无需 Token）

| 方法   | 路径                    | 说明   |
|------|------------------------|------|
| POST | /api/user/register     | 注册   |
| POST | /api/user/login        | 登录   |
| GET  | /api/user/profile      | 个人信息 |

#### 商品接口（无需 Token）

| 方法  | 路径                          | 说明     |
|-----|------------------------------|--------|
| GET | /api/product/list            | 商品列表   |
| GET | /api/product/detail/{id}     | 商品详情   |

#### 秒杀接口（需要 Token）

| 方法   | 路径                               | 说明       |
|------|-----------------------------------|----------|
| GET  | /api/seckill/activities            | 活动列表     |
| POST | /api/seckill/do/{activityId}       | 参与秒杀     |

#### 订单接口（需要 Token）

| 方法   | 路径                              | 说明   |
|------|----------------------------------|------|
| GET  | /api/order/{orderNo}             | 查询订单 |
| POST | /api/order/{orderNo}/pay         | 支付订单 |

**请求头格式（需要 Token 的接口）：**
```
Authorization: Bearer <你的JWT Token>
```

---

### 6.3 完整场景演示（curl）

以下演示从注册到秒杀、支付的完整用户旅程。

#### 第一步：注册账号

```bash
curl -X POST http://localhost:18080/api/user/register \
  -H "Content-Type: application/json" \
  -d '{"username":"testuser","password":"Test123456","phone":"13800138000"}'
```

成功响应：
```json
{"code": 200, "message": "success", "data": null}
```

#### 第二步：登录获取 Token

```bash
curl -X POST http://localhost:18080/api/user/login \
  -H "Content-Type: application/json" \
  -d '{"username":"testuser","password":"Test123456"}'
```

成功响应：
```json
{
  "code": 200,
  "data": {
    "token": "eyJhbGciOiJIUzI1NiJ9...",
    "userId": 1,
    "username": "testuser"
  }
}
```

> 将 `token` 值保存为后续请求使用：`TOKEN=eyJhbGciOiJIUzI1NiJ9...`

#### 第三步：查看秒杀活动

```bash
curl http://localhost:18080/api/seckill/activities \
  -H "Authorization: Bearer $TOKEN"
```

响应示例：
```json
{
  "code": 200,
  "data": [
    {
      "id": 1,
      "productId": 1,
      "seckillPrice": 4999.00,
      "availableStock": 100,
      "perLimit": 1,
      "startTime": "2024-01-01T10:00:00",
      "endTime": "2024-01-01T12:00:00",
      "status": 1
    }
  ]
}
```

#### 第四步：参与秒杀

```bash
curl -X POST http://localhost:18080/api/seckill/do/1 \
  -H "Authorization: Bearer $TOKEN"
```

成功响应（立即返回，订单异步创建）：
```json
{
  "code": 200,
  "data": {
    "orderNo": "17351234567891234abcd",
    "message": "秒杀成功，请尽快完成支付"
  }
}
```

常见失败响应：
```json
{"code": 3004, "message": "库存不足，手慢了"}
{"code": 3005, "message": "您已参与过该秒杀活动"}
{"code": 3002, "message": "秒杀活动未开始"}
```

#### 第五步：查询订单

> 注意：订单由 MQ 异步创建，秒杀成功后稍等约 1 秒再查询。

```bash
curl http://localhost:18080/api/order/17351234567891234abcd \
  -H "Authorization: Bearer $TOKEN"
```

成功响应：
```json
{
  "code": 200,
  "data": {
    "orderNo": "17351234567891234abcd",
    "userId": 1,
    "productId": 1,
    "amount": 4999.00,
    "quantity": 1,
    "status": 0,
    "expireAt": "2024-01-01T10:30:00"
  }
}
```

> `status`: `0`=待支付，`1`=已支付，`2`=已取消

#### 第六步：支付订单

```bash
curl -X POST http://localhost:18080/api/order/17351234567891234abcd/pay \
  -H "Authorization: Bearer $TOKEN"
```

成功响应：
```json
{"code": 200, "message": "success", "data": null}
```

再次查询订单，`status` 变为 `1`（已支付）。

#### 其他场景：查看商品列表（无需登录）

```bash
curl http://localhost:18080/api/product/list
```

---

## 7. 常见问题排查

### Q: docker compose up 后某服务一直重启

**检查日志：**
```bash
docker logs market-order-service --tail=50
```

常见原因：
- **数据库连接失败** — mysql 容器尚未健康，等待 10-30 秒后服务会自动重试
- **RabbitMQ 未就绪** — 同上，等待 healthcheck 通过

### Q: 秒杀成功但查询订单返回"订单不存在"

MQ 异步创建有延迟，等待 1-3 秒后重试。若长时间不出现：
```bash
# 检查 RabbitMQ 队列是否有积压
docker exec market-rabbitmq rabbitmqctl list_queues name messages

# 检查 order-service 日志
docker logs market-order-service -f
```

### Q: 秒杀接口返回 429

触发了限流（100 req/s），稍等后重试。正常使用不会触发。

### Q: 提示 Token 无效或已过期

需要重新登录获取新的 JWT Token。默认有效期为配置的 `jwt.expiration` 秒。

### Q: 重置测试数据

```bash
# 进入 MySQL 容器清空订单和重置库存
docker exec -it market-mysql mysql -uroot -proot123 market

-- 清空订单
TRUNCATE TABLE orders;
-- 重置秒杀库存
UPDATE seckill_activities SET available_stock = total_stock, status = 1;
-- 退出
exit;

# 清空 Redis 中的秒杀相关 key
docker exec market-redis redis-cli KEYS "seckill:*" | xargs docker exec market-redis redis-cli DEL
```

### Q: 如何修改秒杀活动时间让其立即可用

```bash
docker exec -it market-mysql mysql -uroot -proot123 market -e \
  "UPDATE seckill_activities SET start_time=NOW(), end_time=DATE_ADD(NOW(), INTERVAL 2 HOUR), status=1;"
```

---

*文档生成时间：2026-04-23 | 项目版本：1.0.0*
