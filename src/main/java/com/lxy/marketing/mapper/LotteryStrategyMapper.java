package com.lxy.marketing.mapper;

import com.lxy.marketing.entity.LotteryStrategy;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface LotteryStrategyMapper {

    // 保留已关闭的策略，方便业务层区分“已关闭”和“不存在”。
    @Select("SELECT id, name, description, enabled, fallback_prize_id, created_at, updated_at " +
            "FROM lottery_strategy WHERE id = #{id}")
    LotteryStrategy selectById(@Param("id") Long id);
}
