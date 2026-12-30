package com.lxy.marketing.dto;

import com.lxy.marketing.entity.LotteryRecord;

public class LotteryDrawResponse {
    private final String requestId;
    private final String userId;
    private final Long strategyId;
    private final Long candidatePrizeId;
    private final Long finalPrizeId;
    private final int rewardAmount;
    private final String resultReason;

    public LotteryDrawResponse(LotteryRecord record) {
        this.requestId = record.getRequestId();
        this.userId = record.getUserId();
        this.strategyId = record.getStrategyId();
        this.candidatePrizeId = record.getCandidatePrizeId();
        this.finalPrizeId = record.getFinalPrizeId();
        this.rewardAmount = record.getRewardAmount();
        this.resultReason = record.getResultReason();
    }

    public String getRequestId() {
        return requestId;
    }

    public String getUserId() {
        return userId;
    }

    public Long getStrategyId() {
        return strategyId;
    }

    public Long getCandidatePrizeId() {
        return candidatePrizeId;
    }

    public Long getFinalPrizeId() {
        return finalPrizeId;
    }

    public int getRewardAmount() {
        return rewardAmount;
    }

    public String getResultReason() {
        return resultReason;
    }
}
