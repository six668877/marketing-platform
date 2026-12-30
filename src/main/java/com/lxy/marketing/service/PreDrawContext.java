package com.lxy.marketing.service;

import com.lxy.marketing.entity.LotteryPrize;

import java.util.Collections;
import java.util.List;
import java.util.function.LongUnaryOperator;

/** 每次抽奖单独创建，节点不保存本次请求的任何状态。 */
final class PreDrawContext {
    final Long strategyId;
    final boolean blacklisted;
    final long consumedPoints;
    final List<LotteryPrize> prizes;
    final StrategyArmory.Snapshot beforeQuery;
    final LongUnaryOperator randomBelow;

    private ProbabilityTable selectedTable;
    private LotteryPrize candidatePrize;

    PreDrawContext(Long strategyId, boolean blacklisted, long consumedPoints, List<LotteryPrize> prizes,
                   StrategyArmory.Snapshot beforeQuery, LongUnaryOperator randomBelow) {
        this.strategyId = strategyId;
        this.blacklisted = blacklisted;
        this.consumedPoints = consumedPoints;
        this.prizes = Collections.unmodifiableList(prizes);
        this.beforeQuery = beforeQuery;
        this.randomBelow = randomBelow;
    }

    void selectTable(ProbabilityTable table) {
        if (selectedTable != null) {
            throw new IllegalStateException("本次抽奖已选择奖池");
        }
        selectedTable = table;
    }

    ProbabilityTable selectedTable() {
        if (selectedTable == null) {
            throw new IllegalStateException("尚未选择奖池");
        }
        return selectedTable;
    }

    void setCandidatePrize(LotteryPrize prize) {
        if (candidatePrize != null) {
            throw new IllegalStateException("本次抽奖已产生候选奖品");
        }
        candidatePrize = prize;
    }

    LotteryPrize candidatePrize() {
        if (candidatePrize == null) {
            throw new IllegalStateException("尚未产生候选奖品");
        }
        return candidatePrize;
    }
}
