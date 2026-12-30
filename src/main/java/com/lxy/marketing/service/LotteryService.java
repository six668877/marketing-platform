package com.lxy.marketing.service;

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
