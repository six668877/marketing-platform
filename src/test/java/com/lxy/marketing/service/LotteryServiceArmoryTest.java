package com.lxy.marketing.service;

import com.lxy.marketing.dto.LotteryRuleResult;
import com.lxy.marketing.entity.LotteryPrize;
import com.lxy.marketing.entity.LotteryStrategy;
import com.lxy.marketing.mapper.LotteryPrizeMapper;
import com.lxy.marketing.mapper.LotteryStrategyMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LotteryServiceArmoryTest {
    private final LotteryStrategyMapper strategies = mock(LotteryStrategyMapper.class);
    private final LotteryPrizeMapper prizes = mock(LotteryPrizeMapper.class);
    private final LotteryService service = new LotteryService(strategies, prizes);
    private final List<LotteryPrize> pool = Arrays.asList(
            prize(1, 5000), prize(2, 3000), prize(3, 1500), prize(4, 400), prize(5, 100));

    private static LotteryPrize prize(long id, int weight) {
        LotteryPrize prize = new LotteryPrize();
        prize.setStrategyId(1002L);
        prize.setId(id);
        prize.setWeight(weight);
        prize.setEnabled(true);
        return prize;
    }

    @BeforeEach
    void prepareStrategy() {
        LotteryStrategy strategy = new LotteryStrategy();
        strategy.setId(1002L);
        strategy.setFallbackPrizeId(1L);
        strategy.setEnabled(true);
        when(strategies.selectById(1002L)).thenReturn(strategy);
        when(prizes.selectEnabledByStrategyId(1002L)).thenReturn(pool);
    }

    @ParameterizedTest
    @CsvSource({"0, 10000", "1000, 5000", "3000, 2000"})
    void everyTicketMatchesV1(long points, int total) {
        for (int i = 0; i < total; i++) {
            int ticket = i;
            LotteryRuleResult result = service.drawWithRules(1002L, false, points, 10L, bound -> {
                assertThat(bound).isEqualTo(total);
                return ticket;
            });
            LotteryPrize expected = linearPickV1(points, ticket);
            assertThat(result.getCandidatePrize()).as("points=%d ticket=%d", points, ticket).isSameAs(expected);
            assertThat(result.getFinalPrize()).isSameAs(expected);
        }
        System.out.printf("P1 points=%d checked=%d mismatches=0%n", points, total);
    }

    // 独立保留 1.0 的筛选和线性累加逻辑，避免用新概率表验证自己。
    private LotteryPrize linearPickV1(long points, long ticket) {
        long upper = 0;
        for (LotteryPrize prize : pool) {
            long id = prize.getId();
            if (points >= 1000 && !(id == 3 || id == 4 || id == 5 || (points < 3000 && id == 2))) {
                continue;
            }
            upper += prize.getWeight();
            if (ticket < upper) {
                return prize;
            }
        }
        throw new AssertionError("随机位置超出 1.0 奖池范围");
    }

    @Test
    void sameWeightsUseCurrentPrizeAndUnlockData() {
        LotteryRuleResult first = service.drawWithRules(1002L, false, 3000, 0, bound -> bound - 1);
        assertThat(first.getFinalPrize()).isSameAs(pool.get(4));
        LotteryPrize changed = prize(5, 100);
        changed.setUnlockCount(10);
        changed.setTotalStock(10);
        changed.setRemainingStock(0);
        pool.set(4, changed);
        LotteryRuleResult next = service.drawWithRules(1002L, false, 3000, 0, bound -> bound - 1);
        assertThat(next.getCandidatePrize()).isSameAs(changed);
        assertThat(next.getResultReason()).isEqualTo(LotteryRuleResult.ResultReason.NOT_UNLOCKED);
        assertThat(next.getFinalPrize()).isSameAs(pool.get(0));
    }

    @Test
    void weightChangeRefreshesBeforeDrawingTheNextTicket() {
        LotteryRuleResult first = service.drawWithRules(1002L, false, 3000, 0, bound -> 1500);
        assertThat(first.getCandidatePrize().getId()).isEqualTo(4);
        pool.get(2).setWeight(1501);
        LotteryRuleResult second = service.drawWithRules(1002L, false, 3000, 0, bound -> {
            assertThat(bound).isEqualTo(2001);
            return 1500;
        });
        assertThat(second.getCandidatePrize().getId()).isEqualTo(3);
    }
}
