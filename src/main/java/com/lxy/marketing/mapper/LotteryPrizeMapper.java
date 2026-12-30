package com.lxy.marketing.mapper;

import com.lxy.marketing.entity.LotteryPrize;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface LotteryPrizeMapper {

    // 已发完的奖品仍需展示，只过滤未启用的奖品。
    @Select("SELECT id, strategy_id, name, type, reward_min, reward_max, weight, " +
            "total_stock, remaining_stock, unlock_count, sort_order, enabled, created_at, updated_at " +
            "FROM lottery_prize " +
            "WHERE strategy_id = #{strategyId} AND enabled = 1 " +
            "ORDER BY sort_order, id")
    List<LotteryPrize> selectEnabledByStrategyId(@Param("strategyId") Long strategyId);

    // 判断和扣减在同一条 SQL 中完成。不限量奖品的库存为 null，不参与扣减。
    @Update("UPDATE lottery_prize SET remaining_stock = remaining_stock - 1 " +
            "WHERE id = #{prizeId} AND strategy_id = #{strategyId} AND enabled = 1 AND remaining_stock > 0")
    int deductStock(@Param("strategyId") Long strategyId, @Param("prizeId") Long prizeId);

    // 扣减失败后用锁定读核对最新库存。奖品被禁用、归属不符或不限量时返回 null。
    @Select("SELECT remaining_stock FROM lottery_prize " +
            "WHERE id = #{prizeId} AND strategy_id = #{strategyId} AND enabled = 1 FOR UPDATE")
    Integer selectRemainingStockForUpdate(@Param("strategyId") Long strategyId, @Param("prizeId") Long prizeId);
}
