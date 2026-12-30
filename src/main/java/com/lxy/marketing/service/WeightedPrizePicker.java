package com.lxy.marketing.service;

import com.lxy.marketing.entity.LotteryPrize;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongUnaryOperator;

final class WeightedPrizePicker {
    private WeightedPrizePicker() {
    }

    static LotteryPrize pick(List<LotteryPrize> prizes) {
        return pick(prizes, bound -> ThreadLocalRandom.current().nextLong(bound));
    }

    // 随机源接收总权重，返回 [0, 总权重) 内的整数。测试可以指定边界值。
    static LotteryPrize pick(List<LotteryPrize> prizes, LongUnaryOperator randomBelow) {
        if (prizes == null || prizes.isEmpty()) {
            throw new IllegalArgumentException("奖池不能为空");
        }

        long totalWeight = 0;
        for (LotteryPrize prize : prizes) {
            if (prize == null || prize.getWeight() <= 0) {
                throw new IllegalArgumentException("每个奖品都必须配置正整数权重");
            }
            totalWeight += prize.getWeight();
        }

        long ticket = randomBelow.applyAsLong(totalWeight);
        if (ticket < 0 || ticket >= totalWeight) {
            throw new IllegalArgumentException("随机数超出奖池权重范围");
        }

        long upperBound = 0;
        for (LotteryPrize prize : prizes) {
            upperBound += prize.getWeight();
            // 右边界属于下一个奖品，例如首项权重为 5000 时只命中 0 到 4999。
            if (ticket < upperBound) {
                return prize;
            }
        }
        throw new IllegalStateException("抽奖过程中候选奖池的权重发生变化");
    }
}
