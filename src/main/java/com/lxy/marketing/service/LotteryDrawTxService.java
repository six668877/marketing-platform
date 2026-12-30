package com.lxy.marketing.service;

import com.lxy.marketing.dto.LotteryRuleResult;
import com.lxy.marketing.entity.LotteryPrize;
import com.lxy.marketing.entity.LotteryRecord;
import com.lxy.marketing.mapper.LotteryPrizeMapper;
import com.lxy.marketing.mapper.LotteryRecordMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.ThreadLocalRandom;

@Service
public class LotteryDrawTxService {
    private final LotteryRecordMapper records;
    private final RuleTreeEngine ruleTree;
    private final LotteryService lotteryService;
    private final MockUserService users;

    public LotteryDrawTxService(LotteryRecordMapper records, LotteryPrizeMapper prizes,
                                LotteryService lotteryService, MockUserService users) {
        this(records, lotteryService, users, RuleTreeEngine.defaults(prizes));
    }

    @Autowired
    LotteryDrawTxService(LotteryRecordMapper records, LotteryService lotteryService,
                         MockUserService users, RuleTreeEngine ruleTree) {
        this.records = records;
        this.ruleTree = ruleTree;
        this.lotteryService = lotteryService;
        this.users = users;
    }

    @Transactional(rollbackFor = Exception.class)
    public LotteryRecord draw(String requestId, String userId, Long strategyId) {
        long historyCount = records.countByUserIdAndStrategyId(userId, strategyId);
        LotteryRuleResult evaluated = lotteryService.drawWithRules(strategyId, users.isBlacklisted(userId),
                users.getConsumedPoints(userId), historyCount);
        LotteryRuleResult result = ruleTree.settle(strategyId, evaluated, historyCount);
        LotteryPrize prize = result.getFinalPrize();

        LotteryRecord record = new LotteryRecord();
        record.setRequestId(requestId);
        record.setUserId(userId);
        record.setStrategyId(strategyId);
        LotteryPrize candidate = result.getCandidatePrize();
        record.setCandidatePrizeId(candidate == null ? null : candidate.getId());
        record.setFinalPrizeId(prize.getId());
        record.setRewardAmount(rewardAmount(prize));
        record.setResultReason(result.getResultReason().name());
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
