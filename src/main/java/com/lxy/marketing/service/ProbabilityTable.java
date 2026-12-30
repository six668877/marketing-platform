package com.lxy.marketing.service;

import com.lxy.marketing.entity.LotteryPrize;

import java.util.Arrays;
import java.util.List;
import java.util.function.IntPredicate;

/** 每个入选奖品只占一个区间，区间右端点不包含在内。 */
final class ProbabilityTable {
    private final long[] upperBounds;
    private final int[] prizeIndexes;

    ProbabilityTable(int[] weights, IntPredicate includeIndex) {
        long[] bounds = new long[weights.length];
        int[] indexes = new int[weights.length];
        long total = 0;
        int size = 0;
        for (int i = 0; i < weights.length; i++) {
            if (weights[i] <= 0) {
                throw new IllegalArgumentException("每个奖品都必须配置正整数权重");
            }
            if (includeIndex.test(i)) {
                total += weights[i];
                bounds[size] = total;
                indexes[size] = i;
                size++;
            }
        }
        upperBounds = Arrays.copyOf(bounds, size);
        prizeIndexes = Arrays.copyOf(indexes, size);
    }

    static int[] weightsOf(List<LotteryPrize> prizes) {
        if (prizes == null || prizes.isEmpty()) {
            throw new IllegalArgumentException("奖池不能为空");
        }
        int[] weights = new int[prizes.size()];
        int i = 0;
        for (LotteryPrize prize : prizes) {
            if (prize == null) {
                throw new IllegalArgumentException("奖品不能为空");
            }
            weights[i++] = prize.getWeight();
        }
        return weights;
    }

    boolean isEmpty() {
        return upperBounds.length == 0;
    }

    long totalWeight() {
        return isEmpty() ? 0 : upperBounds[upperBounds.length - 1];
    }

    int prizeIndex(long ticket) {
        if (ticket < 0 || ticket >= totalWeight()) {
            throw new IllegalArgumentException("随机数超出奖池权重范围");
        }
        // 找到第一个严格大于 ticket 的上界，返回在本次完整奖品列表中的下标。
        int left = 0;
        int right = upperBounds.length - 1;
        while (left < right) {
            int mid = left + (right - left) / 2;
            if (ticket < upperBounds[mid]) {
                right = mid;
            } else {
                left = mid + 1;
            }
        }
        return prizeIndexes[left];
    }
}
