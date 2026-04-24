package com.market.order.controller;

import com.market.common.response.Result;
import com.market.order.entity.Order;
import com.market.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/order")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @GetMapping("/{orderNo}")
    public Result<Order> queryOrder(@PathVariable String orderNo,
                                    @RequestHeader("X-User-Id") Long userId) {
        return orderService.queryOrder(orderNo, userId);
    }

    @PostMapping("/{orderNo}/pay")
    public Result<Void> payOrder(@PathVariable String orderNo,
                                 @RequestHeader("X-User-Id") Long userId) {
        return orderService.payOrder(orderNo, userId);
    }
}
