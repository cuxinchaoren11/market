package com.market.common.exception;

import lombok.Getter;

@Getter
public enum ErrorCode {

    // 通用
    PARAM_ERROR(400, "参数错误"),
    UNAUTHORIZED(401, "未登录或Token已过期"),
    FORBIDDEN(403, "无权限"),
    NOT_FOUND(404, "资源不存在"),
    SYSTEM_ERROR(500, "系统繁忙，请稍后重试"),

    // 用户
    USER_NOT_EXIST(1001, "用户不存在"),
    USER_ALREADY_EXIST(1002, "用户名已被注册"),
    PASSWORD_ERROR(1003, "密码错误"),

    // 商品
    PRODUCT_NOT_EXIST(2001, "商品不存在"),
    PRODUCT_OFFLINE(2002, "商品已下架"),

    // 秒杀
    SECKILL_NOT_EXIST(3001, "秒杀活动不存在"),
    SECKILL_NOT_STARTED(3002, "秒杀活动未开始"),
    SECKILL_ENDED(3003, "秒杀活动已结束"),
    SECKILL_STOCK_EMPTY(3004, "库存不足，手慢了"),
    SECKILL_REPEAT(3005, "您已参与过该秒杀活动"),
    SECKILL_LIMIT_EXCEEDED(3006, "超过购买限制"),

    // 订单
    ORDER_NOT_EXIST(4001, "订单不存在"),
    ORDER_STATUS_ERROR(4002, "订单状态异常");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
