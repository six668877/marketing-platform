package com.lxy.marketing.mapper;

import com.lxy.marketing.entity.LotteryPrize;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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
}
