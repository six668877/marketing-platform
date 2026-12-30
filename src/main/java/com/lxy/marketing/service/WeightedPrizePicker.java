package com.lxy.marketing.service;

import com.lxy.marketing.entity.LotteryPrize;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongUnaryOperator;

final class WeightedPrizePicker {
    private WeightedPrizePicker() {
    }

    static LotteryPrize pick(List<LotteryPrize> prizes) {
        return pick(prizes, ThreadLocalRandom.current()::nextLong);
    }

    // 随机源接收总权重，返回 [0, 总权重) 内的整数。测试可以指定边界值。
    static LotteryPrize pick(List<LotteryPrize> prizes, LongUnaryOperator randomBelow) {
        ProbabilityTable table = new ProbabilityTable(ProbabilityTable.weightsOf(prizes), i -> true);
        return pick(prizes, table, randomBelow);
    }

    static LotteryPrize pick(List<LotteryPrize> prizes, ProbabilityTable table, LongUnaryOperator randomBelow) {
        if (table.isEmpty()) {
            throw new IllegalArgumentException("奖池不能为空");
        }
        long ticket = randomBelow.applyAsLong(table.totalWeight());
        return prizes.get(table.prizeIndex(ticket));
    }
}
