package com.market.seckill.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.market.seckill.entity.SeckillActivity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SeckillActivityMapper extends BaseMapper<SeckillActivity> {

    @Update("UPDATE seckill_activities SET available_stock = available_stock - #{quantity} " +
            "WHERE id = #{activityId} AND available_stock >= #{quantity}")
    int deductDbStock(@Param("activityId") Long activityId, @Param("quantity") int quantity);

    @Update("UPDATE seckill_activities SET available_stock = available_stock + #{quantity} " +
            "WHERE id = #{activityId}")
    int restoreDbStock(@Param("activityId") Long activityId, @Param("quantity") int quantity);
}
