package com.lxy.marketing.service;

import com.lxy.marketing.dto.LotteryRuleResult;
import com.lxy.marketing.dto.LotteryRuleResult.ResultReason;
import com.lxy.marketing.dto.LotteryStrategyResponse;
import com.lxy.marketing.dto.LotteryStrategyResponse.PrizeItem;
import com.lxy.marketing.entity.LotteryPrize;
import com.lxy.marketing.entity.LotteryStrategy;
import com.lxy.marketing.mapper.LotteryPrizeMapper;
import com.lxy.marketing.mapper.LotteryStrategyMapper;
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

    public LotteryService(LotteryStrategyMapper strategyMapper, LotteryPrizeMapper prizeMapper) {
        this.strategyMapper = strategyMapper;
        this.prizeMapper = prizeMapper;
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
        requireEnabledStrategy(strategyId);
        List<LotteryPrize> prizes = prizeMapper.selectEnabledByStrategyId(strategyId);
        return WeightedPrizePicker.pick(prizes);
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
        LotteryStrategy strategy = requireEnabledStrategy(strategyId);
        List<LotteryPrize> prizes = prizeMapper.selectEnabledByStrategyId(strategyId);
        // 分档可能排除兜底奖品，所以先在原始奖池中找到它。
        LotteryPrize fallback = requireFallbackPrize(strategy, prizes);
        if (blacklisted) {
            return new LotteryRuleResult(null, fallback, fallback, ResultReason.BLACKLIST);
        }

        List<LotteryPrize> pool = filterByPoints(strategyId, consumedPoints, prizes);
        if (pool.isEmpty()) {
            return new LotteryRuleResult(null, fallback, fallback, ResultReason.EMPTY_POOL);
        }

        // 先按分档后的权重抽一次，再检查解锁条件，未解锁时不重抽。
        LotteryPrize candidate = WeightedPrizePicker.pick(pool, randomBelow);
        if (historyCount < candidate.getUnlockCount()) {
            return new LotteryRuleResult(candidate, fallback, fallback, ResultReason.NOT_UNLOCKED);
        }
        return new LotteryRuleResult(candidate, candidate, fallback, ResultReason.NORMAL);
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

    private List<LotteryPrize> filterByPoints(long strategyId, long consumedPoints, List<LotteryPrize> prizes) {
        if (strategyId != 1002L || consumedPoints < 1000) {
            return prizes;
        }
        List<LotteryPrize> pool = new ArrayList<>();
        for (LotteryPrize prize : prizes) {
            long id = prize.getId();
            if (id == 3 || id == 4 || id == 5) {
                pool.add(prize);
            } else if (consumedPoints < 3000 && id == 2) {
                pool.add(prize);
            }
        }
        return pool;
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
