package com.market.seckill.controller;

import com.market.common.response.Result;
import com.market.seckill.entity.SeckillActivity;
import com.market.seckill.service.SeckillService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/seckill")
@RequiredArgsConstructor
public class SeckillController {

    private final SeckillService seckillService;

    @GetMapping("/activities")
    public Result<List<SeckillActivity>> activities() {
        return Result.ok(seckillService.listActivities());
    }

    @PostMapping("/do/{activityId}")
    public Result<Map<String, String>> doSeckill(
            @PathVariable Long activityId,
            @RequestHeader("X-User-Id") Long userId) {

        String orderNo = seckillService.doSeckill(activityId, userId);
        return Result.ok(Map.of("orderNo", orderNo, "message", "秒杀成功，请尽快完成支付"));
    }

    // 内部接口：库存回补（供 order-service 调用）
    @PostMapping("/restore-stock")
    public Result<Void> restoreStock(@RequestParam Long activityId,
                                     @RequestParam int quantity) {
        seckillService.restoreStock(activityId, quantity);
        return Result.ok();
    }
}
