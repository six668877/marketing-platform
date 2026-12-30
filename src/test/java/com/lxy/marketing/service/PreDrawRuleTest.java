package com.lxy.marketing.service;

import com.lxy.marketing.entity.LotteryPrize;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.LongUnaryOperator;

import static com.lxy.marketing.service.PreDrawRule.Outcome.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PreDrawRuleTest {
    private final BlacklistRule blacklist = new BlacklistRule();
    private final StrategyArmory armory = new StrategyArmory();
    private final ConsumptionTierRule tier = new ConsumptionTierRule(armory);
    private final LongUnaryOperator random = mock(LongUnaryOperator.class);

    static List<LotteryPrize> pool() {
        return Arrays.asList(prize(1, 5000), prize(2, 3000), prize(3, 1500), prize(4, 400), prize(5, 100));
    }

    private static LotteryPrize prize(long id, int weight) {
        LotteryPrize prize = new LotteryPrize();
        prize.setId(id);
        prize.setStrategyId(1002L);
        prize.setEnabled(true);
        prize.setWeight(weight);
        return prize;
    }

    private PreDrawContext context(boolean blocked, long points) {
        return new PreDrawContext(1002L, blocked, points, pool(), armory.current(1002L), random);
    }

    @Test
    void c01BlacklistStops() {
        assertThat(blacklist.apply(context(true, 0))).isEqualTo(BLACKLIST);
    }

    @Test
    void c02OrdinaryUserContinues() {
        assertThat(blacklist.apply(context(false, 0))).isEqualTo(CONTINUE);
    }

    @Test
    void c03BlacklistOverridesHighSpending() {
        assertThat(blacklist.apply(context(true, 5000))).isEqualTo(BLACKLIST);
        verifyNoInteractions(random);
    }

    private void checkTier(long points, long total, int firstPrizeIndex) {
        PreDrawContext context = context(false, points);
        assertThat(tier.apply(context)).isEqualTo(CONTINUE);
        assertThat(context.selectedTable().totalWeight()).isEqualTo(total);
        assertThat(context.selectedTable().prizeIndex(0)).isEqualTo(firstPrizeIndex);
        verifyNoInteractions(random);
    }

    @Test
    void c04At999UseFullPool() {
        checkTier(999, 10000, 0);
    }

    @Test
    void c05At1000UseMiddlePool() {
        checkTier(1000, 5000, 1);
    }

    @Test
    void c06At2999StayInMiddlePool() {
        checkTier(2999, 5000, 1);
    }

    @Test
    void c07At3000UseHighPool() {
        checkTier(3000, 2000, 2);
    }

    @Test
    void c08OtherStrategiesKeepFullPool() {
        List<LotteryPrize> prizes = pool();
        prizes.forEach(prize -> prize.setStrategyId(2001L));
        PreDrawContext context = new PreDrawContext(2001L, false, 5000, prizes, null, random);
        assertThat(tier.apply(context)).isEqualTo(CONTINUE);
        assertThat(context.selectedTable().totalWeight()).isEqualTo(10000);
        assertThat(context.selectedTable().prizeIndex(0)).isZero();
    }

    @Test
    void c09EmptyTierStopsBeforeRandomDraw() {
        PreDrawContext context = new PreDrawContext(1002L, false, 3000,
                Collections.singletonList(prize(1, 5000)), null, random);
        assertThat(tier.apply(context)).isEqualTo(EMPTY_POOL);
        verifyNoInteractions(random);
    }

    @Test
    void c10ProbabilityRuleProducesOnlyACandidate() {
        PreDrawContext context = context(false, 3000);
        tier.apply(context);
        when(random.applyAsLong(2000L)).thenReturn(1500L);
        assertThat(new ProbabilityDrawRule().apply(context)).isEqualTo(CANDIDATE_READY);
        assertThat(context.candidatePrize()).isSameAs(context.prizes.get(3));
        verify(random).applyAsLong(2000L);
    }
}
