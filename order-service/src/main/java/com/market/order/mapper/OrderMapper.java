package com.market.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.market.order.entity.Order;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    @Update("UPDATE orders SET status = 2 WHERE id = #{orderId} AND status = 0")
    int cancelOrder(@Param("orderId") Long orderId);

    @Update("UPDATE orders SET status = 1 WHERE order_no = #{orderNo} AND status = 0")
    int payOrder(@Param("orderNo") String orderNo);
}
