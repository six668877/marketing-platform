package com.lxy.marketing.mapper;

import com.lxy.marketing.entity.LotteryRecord;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface LotteryRecordMapper {

    // 请求号全局唯一。查到记录后由业务层核对用户和策略。
    @Select("SELECT id, request_id, user_id, strategy_id, candidate_prize_id, final_prize_id, " +
            "reward_amount, result_reason, created_at FROM lottery_record WHERE request_id = #{requestId}")
    LotteryRecord selectByRequestId(@Param("requestId") String requestId);

    @Select("SELECT COUNT(*) FROM lottery_record WHERE user_id = #{userId} AND strategy_id = #{strategyId}")
    long countByUserIdAndStrategyId(@Param("userId") String userId, @Param("strategyId") Long strategyId);

    // 保留唯一键冲突异常，让上层事务能一起回滚本次库存扣减。
    @Insert("INSERT INTO lottery_record (request_id, user_id, strategy_id, candidate_prize_id, " +
            "final_prize_id, reward_amount, result_reason) " +
            "VALUES (#{requestId}, #{userId}, #{strategyId}, #{candidatePrizeId,jdbcType=BIGINT}, " +
            "#{finalPrizeId}, #{rewardAmount}, #{resultReason})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(LotteryRecord record);
}
