package com.lxy.marketing.service;

import com.lxy.marketing.dto.LotteryRuleResult;
import com.lxy.marketing.dto.LotteryRuleResult.ResultReason;
import com.lxy.marketing.dto.LotteryStrategyResponse;
import com.lxy.marketing.dto.LotteryStrategyResponse.PrizeItem;
import com.lxy.marketing.entity.LotteryPrize;
import com.lxy.marketing.entity.LotteryStrategy;
import com.lxy.marketing.mapper.LotteryPrizeMapper;
import com.lxy.marketing.mapper.LotteryStrategyMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongUnaryOperator;

@Service
public class LotteryService {
    private final LotteryStrategyMapper strategyMapper;
    private final LotteryPrizeMapper prizeMapper;
    private final StrategyArmory armory;
    private final PreDrawRuleChain preDrawChain;
    private final RuleTreeEngine ruleTree;

    public LotteryService(LotteryStrategyMapper strategyMapper, LotteryPrizeMapper prizeMapper) {
        this(strategyMapper, prizeMapper, new StrategyArmory());
    }

    private LotteryService(LotteryStrategyMapper strategyMapper, LotteryPrizeMapper prizeMapper, StrategyArmory armory) {
        this(strategyMapper, prizeMapper, armory, PreDrawRuleChain.defaults(armory));
    }

    LotteryService(LotteryStrategyMapper strategyMapper, LotteryPrizeMapper prizeMapper,
                   StrategyArmory armory, PreDrawRuleChain preDrawChain) {
        this(strategyMapper, prizeMapper, armory, preDrawChain, RuleTreeEngine.defaults(prizeMapper));
    }

    @Autowired
    LotteryService(LotteryStrategyMapper strategyMapper, LotteryPrizeMapper prizeMapper,
                   StrategyArmory armory, PreDrawRuleChain preDrawChain, RuleTreeEngine ruleTree) {
        this.strategyMapper = strategyMapper;
        this.prizeMapper = prizeMapper;
        this.armory = armory;
        this.preDrawChain = preDrawChain;
        this.ruleTree = ruleTree;
    }

    @Transactional(readOnly = true)
    public LotteryStrategyResponse queryStrategyWithPrizes(Long strategyId) {
        LotteryStrategy strategy = requireEnabledStrategy(strategyId);

        List<PrizeItem> items = new ArrayList<>();
        for (LotteryPrize prize : prizeMapper.selectEnabledByStrategyId(strategyId)) {
            // 库存为 null 表示不限量。列表查询只展示状态，不预占库存。
            boolean soldOut = Integer.valueOf(0).equals(prize.getRemainingStock());
            items.add(new PrizeItem(prize.getId(), prize.getName(), prize.getUnlockCount(), soldOut));
        }
        return new LotteryStrategyResponse(strategy.getId(), strategy.getName(), items);
    }

    // 只抽取候选奖品，解锁、库存和最终发奖由后续步骤处理。
    @Transactional(readOnly = true)
    public LotteryPrize drawCandidate(Long strategyId) {
        StrategyArmory.Snapshot beforeQuery = armory.current(strategyId);
        requireEnabledStrategy(strategyId);
        List<LotteryPrize> prizes = prizeMapper.selectEnabledByStrategyId(strategyId);
        ProbabilityTable table = armory.assemble(strategyId, prizes, beforeQuery).tableFor(0);
        return WeightedPrizePicker.pick(prizes, table, ThreadLocalRandom.current()::nextLong);
    }

    // 用户数据由服务端提供。历史次数只统计该用户在本策略下已完成的抽奖，不含本次。
    @Transactional(readOnly = true)
    public LotteryRuleResult drawWithRules(Long strategyId, boolean blacklisted, long consumedPoints, long historyCount) {
        return drawWithRules(strategyId, blacklisted, consumedPoints, historyCount,
                bound -> ThreadLocalRandom.current().nextLong(bound));
    }

    LotteryRuleResult drawWithRules(Long strategyId, boolean blacklisted, long consumedPoints,
                                    long historyCount, LongUnaryOperator randomBelow) {
        if (consumedPoints < 0 || historyCount < 0) {
            throw new IllegalArgumentException("累计消费积分和历史抽奖次数不能为负数");
        }
        StrategyArmory.Snapshot beforeQuery = armory.current(strategyId);
        LotteryStrategy strategy = requireEnabledStrategy(strategyId);
        List<LotteryPrize> prizes = prizeMapper.selectEnabledByStrategyId(strategyId);
        // 分档可能排除兜底奖品，所以先在原始奖池中找到它。
        LotteryPrize fallback = requireFallbackPrize(strategy, prizes);
        PreDrawContext context = new PreDrawContext(strategyId, blacklisted, consumedPoints, prizes,
                beforeQuery, randomBelow);
        switch (preDrawChain.execute(context)) {
            case BLACKLIST:
                return new LotteryRuleResult(null, fallback, fallback, ResultReason.BLACKLIST);
            case EMPTY_POOL:
                return new LotteryRuleResult(null, fallback, fallback, ResultReason.EMPTY_POOL);
            case CANDIDATE_READY:
                break;
            default:
                throw new IllegalStateException("前置规则未结束");
        }

        return ruleTree.evaluate(strategyId, context.candidatePrize(), fallback, historyCount);
    }

    private LotteryPrize requireFallbackPrize(LotteryStrategy strategy, List<LotteryPrize> prizes) {
        Long fallbackId = strategy.getFallbackPrizeId();
        for (LotteryPrize prize : prizes) {
            if (fallbackId != null && fallbackId.equals(prize.getId())
                    && strategy.getId().equals(prize.getStrategyId()) && prize.isEnabled()) {
                if (prize.getUnlockCount() != 0 || prize.getTotalStock() != null || prize.getRemainingStock() != null) {
                    throw new IllegalStateException("兜底奖品必须无解锁门槛且不限库存");
                }
                return prize;
            }
        }
        throw new IllegalStateException("策略 " + strategy.getId() + " 缺少可用的兜底奖品");
    }

    private LotteryStrategy requireEnabledStrategy(Long strategyId) {
        LotteryStrategy strategy = strategyMapper.selectById(strategyId);
        if (strategy == null) {
            throw new StrategyNotFoundException();
        }
        if (!strategy.isEnabled()) {
            throw new StrategyDisabledException();
        }
        return strategy;
    }

    public static class StrategyNotFoundException extends RuntimeException {
    }

    public static class StrategyDisabledException extends RuntimeException {
    }
}
