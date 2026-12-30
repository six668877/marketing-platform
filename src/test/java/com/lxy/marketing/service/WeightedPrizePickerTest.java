package com.lxy.marketing.service;

import com.lxy.marketing.entity.LotteryPrize;
import com.lxy.marketing.entity.LotteryStrategy;
import com.lxy.marketing.mapper.LotteryPrizeMapper;
import com.lxy.marketing.mapper.LotteryStrategyMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WeightedPrizePickerTest {
    private final List<LotteryPrize> pool = Arrays.asList(
            prize(1, 5000), prize(2, 3000), prize(3, 1500), prize(4, 400), prize(5, 100));

    private static LotteryPrize prize(long id, int weight) {
        LotteryPrize prize = new LotteryPrize();
        prize.setId(id);
        prize.setWeight(weight);
        prize.setEnabled(true);
        return prize;
    }

    @ParameterizedTest
    @CsvSource({
            "0, 1",    "4999, 1",
            "5000, 2", "7999, 2",
            "8000, 3", "9499, 3",
            "9500, 4", "9899, 4",
            "9900, 5", "9999, 5"
    })
    void mapsBothEndsOfEachInterval(long ticket, long expectedId) {
        LotteryPrize result = WeightedPrizePicker.pick(pool, bound -> {
            assertThat(bound).isEqualTo(10_000L);
            return ticket;
        });
        assertThat(result.getId()).isEqualTo(expectedId);
    }

    @Test
    void everyTicketMapsToExactlyTheConfiguredWeight() {
        int[] hits = new int[pool.size()];
        for (int i = 0; i < 10_000; i++) {
            int ticket = i;
            LotteryPrize result = WeightedPrizePicker.pick(pool, bound -> ticket);
            hits[result.getId().intValue() - 1]++;
        }
        assertThat(hits).containsExactly(5000, 3000, 1500, 400, 100);
    }

    @Test
    void usesActualTotalForAnUnevenPool() {
        List<LotteryPrize> smallPool = Arrays.asList(prize(42, 2), prize(9, 5));
        assertThat(WeightedPrizePicker.pick(smallPool, bound -> 1).getId()).isEqualTo(42L);
        LotteryPrize result = WeightedPrizePicker.pick(smallPool, bound -> {
            assertThat(bound).isEqualTo(7L);
            return 2;
        });
        assertThat(result.getId()).isEqualTo(9L);
    }

    @Test
    void handlesTotalWeightBeyondIntegerRange() {
        List<LotteryPrize> largePool = Arrays.asList(prize(1, Integer.MAX_VALUE), prize(2, 1));
        LotteryPrize result = WeightedPrizePicker.pick(largePool, bound -> {
            assertThat(bound).isEqualTo(2_147_483_648L);
            return bound - 1;
        });
        assertThat(result.getId()).isEqualTo(2L);
    }

    @Test
    void alwaysPicksTheOnlyPrize() {
        LotteryPrize only = prize(99, 1);
        assertThat(WeightedPrizePicker.pick(Collections.singletonList(only))).isSameAs(only);
    }

    @Test
    void rejectsMissingOrEmptyPool() {
        assertThatThrownBy(() -> WeightedPrizePicker.pick(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WeightedPrizePicker.pick(Collections.emptyList()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsZeroTotalWeight() {
        List<LotteryPrize> zeroPool = Arrays.asList(prize(1, 0), prize(2, 0));
        assertThatThrownBy(() -> WeightedPrizePicker.pick(zeroPool))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("正整数权重");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void rejectsInvalidWeightEvenWhenTheTotalIsPositive(int invalidWeight) {
        List<LotteryPrize> invalid = Arrays.asList(prize(1, 10), prize(2, invalidWeight));
        assertThatThrownBy(() -> WeightedPrizePicker.pick(invalid, bound -> 0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("正整数权重");
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 10_000})
    void rejectsTicketsOutsideThePool(long ticket) {
        assertThatThrownBy(() -> WeightedPrizePicker.pick(pool, bound -> ticket))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("随机数");
    }

    @Test
    void seededSimulationApproximatesConfiguredProbabilities() {
        SplittableRandom random = new SplittableRandom(1002L);
        int draws = 100_000;
        int[] hits = new int[pool.size()];
        for (int i = 0; i < draws; i++) {
            LotteryPrize result = WeightedPrizePicker.pick(pool, random::nextLong);
            hits[result.getId().intValue() - 1]++;
        }
        System.out.println("Weighted draw counts (seed=1002): " + Arrays.toString(hits));
        for (int i = 0; i < pool.size(); i++) {
            double probability = pool.get(i).getWeight() / 10_000.0;
            // 每个奖品的命中次数允许在期望值上下五个标准差内波动。
            double deviation = Math.sqrt(draws * probability * (1 - probability));
            assertThat(Math.abs(hits[i] - draws * probability))
                    .as("奖品 %s 的命中次数偏差", pool.get(i).getId())
                    .isLessThanOrEqualTo(5 * deviation);
        }
    }

    @Test
    void serviceChecksStrategyBeforeLoadingPrizes() {
        LotteryStrategyMapper strategies = mock(LotteryStrategyMapper.class);
        LotteryPrizeMapper prizes = mock(LotteryPrizeMapper.class);
        LotteryService service = new LotteryService(strategies, prizes);
        when(strategies.selectById(1001L)).thenReturn(new LotteryStrategy());

        assertThatThrownBy(() -> service.drawCandidate(9999L))
                .isInstanceOf(LotteryService.StrategyNotFoundException.class);
        assertThatThrownBy(() -> service.drawCandidate(1001L))
                .isInstanceOf(LotteryService.StrategyDisabledException.class);
        verifyNoInteractions(prizes);
    }

    @Test
    void servicePicksACandidateWithoutCheckingUnlockOrDeductingStock() {
        LotteryStrategyMapper strategies = mock(LotteryStrategyMapper.class);
        LotteryPrizeMapper prizes = mock(LotteryPrizeMapper.class);
        LotteryService service = new LotteryService(strategies, prizes);
        LotteryStrategy strategy = new LotteryStrategy();
        strategy.setEnabled(true);
        LotteryPrize candidate = prize(4, 400);
        candidate.setUnlockCount(5);
        candidate.setRemainingStock(1);
        when(strategies.selectById(1002L)).thenReturn(strategy);
        when(prizes.selectEnabledByStrategyId(1002L)).thenReturn(Collections.singletonList(candidate));

        assertThat(service.drawCandidate(1002L)).isSameAs(candidate);
        assertThat(candidate.getRemainingStock()).isEqualTo(1);
    }
}
