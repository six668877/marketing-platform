package com.lxy.marketing.dto;

import com.lxy.marketing.entity.LotteryPrize;

/** 本次规则判断的结果，尚未扣库存或发奖。 */
public final class LotteryRuleResult {
    public enum ResultReason {
        NORMAL, BLACKLIST, NOT_UNLOCKED, EMPTY_POOL, OUT_OF_STOCK
    }

    // 黑名单和空奖池直接兜底，没有经过随机抽取，候选奖品为 null。
    private final LotteryPrize candidatePrize;
    private final LotteryPrize finalPrize;
    private final LotteryPrize fallbackPrize;
    private final ResultReason resultReason;

    public LotteryRuleResult(LotteryPrize candidatePrize, LotteryPrize finalPrize,
                             LotteryPrize fallbackPrize, ResultReason resultReason) {
        this.candidatePrize = candidatePrize;
        this.finalPrize = finalPrize;
        this.fallbackPrize = fallbackPrize;
        this.resultReason = resultReason;
    }

    public LotteryPrize getCandidatePrize() {
        return candidatePrize;
    }

    public LotteryPrize getFinalPrize() {
        return finalPrize;
    }

    public LotteryPrize getFallbackPrize() {
        return fallbackPrize;
    }

    public ResultReason getResultReason() {
        return resultReason;
    }
}
