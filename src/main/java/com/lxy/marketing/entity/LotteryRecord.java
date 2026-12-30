package com.lxy.marketing.entity;

import java.time.LocalDateTime;

public class LotteryRecord {
    private Long id;
    private String requestId;
    private String userId;
    private Long strategyId;
    // 黑名单或空奖池直接兜底时，没有随机抽取的候选奖品。
    private Long candidatePrizeId;
    private Long finalPrizeId;
    private int rewardAmount;
    private String resultReason;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public Long getStrategyId() {
        return strategyId;
    }

    public void setStrategyId(Long strategyId) {
        this.strategyId = strategyId;
    }

    public Long getCandidatePrizeId() {
        return candidatePrizeId;
    }

    public void setCandidatePrizeId(Long candidatePrizeId) {
        this.candidatePrizeId = candidatePrizeId;
    }

    public Long getFinalPrizeId() {
        return finalPrizeId;
    }

    public void setFinalPrizeId(Long finalPrizeId) {
        this.finalPrizeId = finalPrizeId;
    }

    public int getRewardAmount() {
        return rewardAmount;
    }

    public void setRewardAmount(int rewardAmount) {
        this.rewardAmount = rewardAmount;
    }

    public String getResultReason() {
        return resultReason;
    }

    public void setResultReason(String resultReason) {
        this.resultReason = resultReason;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
