package com.lxy.marketing.service;

import com.lxy.marketing.dto.LotteryRuleResult;
import com.lxy.marketing.dto.LotteryRuleResult.ResultReason;
import com.lxy.marketing.entity.LotteryPrize;

import java.util.EnumSet;
import java.util.Objects;

/** 只在一次规则树执行期间使用。两阶段之间仅传递已有的 LotteryRuleResult。 */
final class RuleTreeContext {
    final Long strategyId;
    final LotteryPrize candidate;
    final LotteryPrize fallback;
    final long historyCount;
    private final EnumSet<RuleTreeNode.Key> visited = EnumSet.noneOf(RuleTreeNode.Key.class);
    private RuleTreeNode.Outcome previous;
    private boolean stockDeducted;
    private LotteryPrize finalPrize;
    private ResultReason reason = ResultReason.NORMAL;

    RuleTreeContext(Long strategyId, LotteryPrize candidate, LotteryPrize fallback, long historyCount) {
        this.strategyId = strategyId;
        this.candidate = Objects.requireNonNull(candidate, "缺少候选奖品");
        this.fallback = Objects.requireNonNull(fallback, "缺少兜底奖品");
        this.historyCount = historyCount;
        this.finalPrize = candidate;
    }

    void visit(RuleTreeNode.Key key, int maxNodes) {
        if (!visited.add(key) || visited.size() > maxNodes) {
            throw new IllegalStateException("规则树重复访问节点或超过执行步数：" + key);
        }
    }

    boolean locked() {
        return historyCount < candidate.getUnlockCount();
    }

    void completed(RuleTreeNode.Outcome outcome) {
        if ((outcome == RuleTreeNode.Outcome.STOCK_SUCCESS && !stockDeducted)
                || (outcome == RuleTreeNode.Outcome.UNLIMITED && candidate.getRemainingStock() != null)
                || (outcome == RuleTreeNode.Outcome.FALLBACK_DONE && reason == ResultReason.NORMAL)) {
            throw new IllegalStateException("规则节点返回结果与实际执行状态不符：" + outcome);
        }
        previous = outcome;
    }

    RuleTreeNode.Outcome previous() {
        return previous;
    }

    void checkStockAllowed() {
        if (locked() || stockDeducted || reason != ResultReason.NORMAL) {
            throw new IllegalStateException("未解锁、已扣减或已兜底的奖品不能扣库存");
        }
    }

    void markStockDeducted() {
        stockDeducted = true;
    }

    void useFallback(ResultReason cause) {
        if (stockDeducted || (cause != ResultReason.NOT_UNLOCKED && cause != ResultReason.OUT_OF_STOCK)) {
            throw new IllegalStateException("非法兜底路径");
        }
        finalPrize = fallback;
        reason = cause;
    }

    LotteryRuleResult result() {
        return new LotteryRuleResult(candidate, finalPrize, fallback, reason);
    }
}
