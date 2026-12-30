package com.lxy.marketing.service;

import com.lxy.marketing.dto.LotteryRuleResult;
import com.lxy.marketing.dto.LotteryRuleResult.ResultReason;
import com.lxy.marketing.entity.LotteryPrize;
import com.lxy.marketing.entity.LotteryRecord;
import com.lxy.marketing.mapper.LotteryPrizeMapper;
import com.lxy.marketing.mapper.LotteryRecordMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.ThreadLocalRandom;

@Service
public class LotteryDrawTxService {
    private final LotteryRecordMapper records;
    private final LotteryPrizeMapper prizes;
    private final LotteryService lotteryService;
    private final MockUserService users;

    public LotteryDrawTxService(LotteryRecordMapper records, LotteryPrizeMapper prizes,
                                LotteryService lotteryService, MockUserService users) {
        this.records = records;
        this.prizes = prizes;
        this.lotteryService = lotteryService;
        this.users = users;
    }

    @Transactional(rollbackFor = Exception.class)
    public LotteryRecord draw(String requestId, String userId, Long strategyId) {
        long historyCount = records.countByUserIdAndStrategyId(userId, strategyId);
        LotteryRuleResult result = lotteryService.drawWithRules(strategyId, users.isBlacklisted(userId),
                users.getConsumedPoints(userId), historyCount);
        LotteryPrize prize = result.getFinalPrize();
        ResultReason reason = result.getResultReason();

        if (prize.getRemainingStock() != null) {
            int updatedRows = prizes.deductStock(strategyId, prize.getId());
            if (updatedRows == 0) {
                Integer stock = prizes.selectRemainingStockForUpdate(strategyId, prize.getId());
                if (!Integer.valueOf(0).equals(stock)) {
                    throw new IllegalStateException("库存扣减失败，奖品状态异常");
                }
                prize = result.getFallbackPrize();
                reason = ResultReason.OUT_OF_STOCK;
            } else if (updatedRows != 1) {
                throw new IllegalStateException("库存扣减行数异常");
            }
        }

        LotteryRecord record = new LotteryRecord();
        record.setRequestId(requestId);
        record.setUserId(userId);
        record.setStrategyId(strategyId);
        LotteryPrize candidate = result.getCandidatePrize();
        record.setCandidatePrizeId(candidate == null ? null : candidate.getId());
        record.setFinalPrizeId(prize.getId());
        record.setRewardAmount(rewardAmount(prize));
        record.setResultReason(reason.name());
        if (records.insert(record) != 1) {
            throw new IllegalStateException("抽奖记录写入失败");
        }
        return record;
    }

    private int rewardAmount(LotteryPrize prize) {
        int min = prize.getRewardMin();
        int max = prize.getRewardMax();
        if (min == max) {
            return min;
        }
        return (int) ThreadLocalRandom.current().nextLong(min, (long) max + 1);
    }
}
