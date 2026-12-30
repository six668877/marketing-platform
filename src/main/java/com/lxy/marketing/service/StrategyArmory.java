package com.lxy.marketing.service;

import com.lxy.marketing.entity.LotteryPrize;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** 一个策略一次发布全部档位。只保存有序的奖品 ID、权重和概率表。 */
@Component
final class StrategyArmory {
    private final ConcurrentHashMap<Long, Snapshot> snapshots = new ConcurrentHashMap<>();

    Snapshot current(Long strategyId) {
        return snapshots.get(strategyId);
    }

    Snapshot assemble(Long strategyId, List<LotteryPrize> prizes, Snapshot beforeQuery) {
        if (beforeQuery != null && beforeQuery.matches(prizes)) {
            return beforeQuery;
        }
        // 只有查询期间没人换过快照，才允许本次配置替换它。构建异常时保留旧值。
        Snapshot published = snapshots.compute(strategyId, (id, current) ->
                current == beforeQuery ? new Snapshot(id, prizes) : current);
        // 并发请求可能读到不同版本。迟到的请求使用自己的配置，不覆盖已发布的快照。
        return published.matches(prizes) ? published : new Snapshot(strategyId, prizes);
    }

    static final class Snapshot {
        private final long[] prizeIds;
        private final int[] weights;
        private final ProbabilityTable ordinary;
        private final ProbabilityTable middle;
        private final ProbabilityTable high;

        private Snapshot(long strategyId, List<LotteryPrize> prizes) {
            weights = ProbabilityTable.weightsOf(prizes);
            prizeIds = new long[prizes.size()];
            int index = 0;
            for (LotteryPrize prize : prizes) {
                prizeIds[index++] = prize.getId();
            }
            ordinary = new ProbabilityTable(weights, i -> true);
            if (strategyId == 1002L) {
                middle = new ProbabilityTable(weights, i -> prizeIds[i] == 2 || inHighTier(prizeIds[i]));
                high = new ProbabilityTable(weights, i -> inHighTier(prizeIds[i]));
            } else {
                middle = high = ordinary;
            }
        }

        private static boolean inHighTier(long id) {
            return id == 3 || id == 4 || id == 5;
        }

        private boolean matches(List<LotteryPrize> prizes) {
            if (prizes == null || prizes.size() != prizeIds.length) {
                return false;
            }
            int i = 0;
            for (LotteryPrize prize : prizes) {
                if (prize == null || prize.getId() != prizeIds[i] || prize.getWeight() != weights[i]) {
                    return false;
                }
                i++;
            }
            return true;
        }

        ProbabilityTable tableFor(long consumedPoints) {
            if (consumedPoints < 1000) {
                return ordinary;
            }
            return consumedPoints < 3000 ? middle : high;
        }
    }
}
