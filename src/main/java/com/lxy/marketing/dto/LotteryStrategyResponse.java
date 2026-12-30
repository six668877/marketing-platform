package com.lxy.marketing.dto;

import java.util.List;

public class LotteryStrategyResponse {
    private final Long strategyId;
    private final String strategyName;
    private final List<PrizeItem> prizes;

    public LotteryStrategyResponse(Long strategyId, String strategyName, List<PrizeItem> prizes) {
        this.strategyId = strategyId;
        this.strategyName = strategyName;
        this.prizes = prizes;
    }

    public Long getStrategyId() {
        return strategyId;
    }

    public String getStrategyName() {
        return strategyName;
    }

    public List<PrizeItem> getPrizes() {
        return prizes;
    }

    public static class PrizeItem {
        private final Long prizeId;
        private final String prizeName;
        private final int unlockCount;
        private final boolean soldOut;

        public PrizeItem(Long prizeId, String prizeName, int unlockCount, boolean soldOut) {
            this.prizeId = prizeId;
            this.prizeName = prizeName;
            this.unlockCount = unlockCount;
            this.soldOut = soldOut;
        }

        public Long getPrizeId() {
            return prizeId;
        }

        public String getPrizeName() {
            return prizeName;
        }

        public int getUnlockCount() {
            return unlockCount;
        }

        public boolean isSoldOut() {
            return soldOut;
        }
    }
}
