-- ============================================================
-- market 数据库初始化脚本
-- ============================================================

CREATE DATABASE IF NOT EXISTS market DEFAULT CHARACTER SET utf8mb4;
USE market;

-- 用户表
CREATE TABLE IF NOT EXISTS users (
    id          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '用户ID',
    username    VARCHAR(50) NOT NULL COMMENT '用户名',
    password    VARCHAR(100) NOT NULL COMMENT '密码(BCrypt)',
    phone       VARCHAR(20)  DEFAULT NULL COMMENT '手机号',
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户表';

-- 商品表
CREATE TABLE IF NOT EXISTS products (
    id          BIGINT          NOT NULL AUTO_INCREMENT COMMENT '商品ID',
    name        VARCHAR(200)    NOT NULL COMMENT '商品名称',
    description TEXT            DEFAULT NULL COMMENT '商品描述',
    price       DECIMAL(10, 2)  NOT NULL COMMENT '原价',
    stock       INT             NOT NULL DEFAULT 0 COMMENT '库存',
    image_url   VARCHAR(500)    DEFAULT NULL COMMENT '商品图片',
    status      TINYINT         NOT NULL DEFAULT 1 COMMENT '状态: 1=上架 0=下架',
    created_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商品表';

-- 秒杀活动表
CREATE TABLE IF NOT EXISTS seckill_activities (
    id              BIGINT          NOT NULL AUTO_INCREMENT COMMENT '活动ID',
    product_id      BIGINT          NOT NULL COMMENT '商品ID',
    seckill_price   DECIMAL(10, 2)  NOT NULL COMMENT '秒杀价',
    total_stock     INT             NOT NULL COMMENT '活动总库存',
    available_stock INT             NOT NULL COMMENT '剩余库存',
    per_limit       INT             NOT NULL DEFAULT 1 COMMENT '每人限购数量',
    start_time      DATETIME        NOT NULL COMMENT '开始时间',
    end_time        DATETIME        NOT NULL COMMENT '结束时间',
    status          TINYINT         NOT NULL DEFAULT 0 COMMENT '0=待开始 1=进行中 2=已结束',
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_product_id (product_id),
    KEY idx_status_time (status, start_time, end_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='秒杀活动表';

-- 订单表
CREATE TABLE IF NOT EXISTS orders (
    id                  BIGINT          NOT NULL AUTO_INCREMENT COMMENT '订单ID',
    order_no            VARCHAR(64)     NOT NULL COMMENT '订单号',
    user_id             BIGINT          NOT NULL COMMENT '用户ID',
    product_id          BIGINT          NOT NULL COMMENT '商品ID',
    product_name        VARCHAR(200)    NOT NULL COMMENT '商品名称快照',
    seckill_activity_id BIGINT          NOT NULL COMMENT '秒杀活动ID',
    amount              DECIMAL(10, 2)  NOT NULL COMMENT '支付金额',
    quantity            INT             NOT NULL DEFAULT 1 COMMENT '购买数量',
    status              TINYINT         NOT NULL DEFAULT 0 COMMENT '0=待支付 1=已支付 2=已取消',
    expire_at           DATETIME        NOT NULL COMMENT '支付超时时间(30分钟)',
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_no (order_no),
    KEY idx_user_id (user_id),
    KEY idx_status_expire (status, expire_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单表';

-- ============================================================
-- 初始化测试数据
-- ============================================================

INSERT INTO products (name, description, price, stock, status) VALUES
('iPhone 15 Pro 256G', '苹果最新旗舰，A17 Pro 芯片', 7999.00, 1000, 1),
('华为 Mate 60 Pro', '麒麟9000S，卫星通话', 6999.00, 500, 1),
('小米 14 Ultra', '徕卡影像，骁龙8Gen3', 5999.00, 800, 1);

INSERT INTO seckill_activities (product_id, seckill_price, total_stock, available_stock, per_limit, start_time, end_time, status) VALUES
(1, 4999.00, 100, 100, 1, DATE_ADD(NOW(), INTERVAL 1 MINUTE), DATE_ADD(NOW(), INTERVAL 2 HOUR), 0),
(2, 3999.00, 50,  50,  1, DATE_ADD(NOW(), INTERVAL 1 MINUTE), DATE_ADD(NOW(), INTERVAL 2 HOUR), 0);
