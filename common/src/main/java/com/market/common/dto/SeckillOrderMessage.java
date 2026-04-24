package com.market.common.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

@Data
public class SeckillOrderMessage implements Serializable {

    private Long activityId;
    private Long productId;
    private Long userId;
    private BigDecimal seckillPrice;
    private Integer quantity;
    private String orderNo;
}
