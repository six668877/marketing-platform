package com.lxy.marketing.service;

import com.lxy.marketing.entity.LotteryPrize;
import com.lxy.marketing.mapper.LotteryPrizeMapper;
import com.lxy.marketing.service.RuleTreeNode.Outcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static com.lxy.marketing.dto.LotteryRuleResult.ResultReason.*;
import static com.lxy.marketing.service.RuleTreeNode.Outcome.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class RuleTreeNodeTest {
    private final LotteryPrizeMapper mapper = mock(LotteryPrizeMapper.class);
    private final StockRuleNode stock = new StockRuleNode(mapper);

    static LotteryPrize prize(long id, int unlockCount, Integer remaining) {
        LotteryPrize prize = new LotteryPrize();
        prize.setId(id);
        prize.setStrategyId(1002L);
        prize.setUnlockCount(unlockCount);
        prize.setTotalStock(remaining);
        prize.setRemainingStock(remaining);
        prize.setEnabled(true);
        prize.setWeight(1);
        return prize;
    }

    private RuleTreeContext context(int required, long history, Integer remaining) {
        return new RuleTreeContext(1002L, prize(5, required, remaining), prize(1, 0, null), history);
    }

    @ParameterizedTest(name = "{0} history={1}, required={2}")
    @CsvSource({"D01,4,5,LOCKED", "D02,5,5,UNLOCKED", "D03,9,10,LOCKED", "D04,10,10,UNLOCKED"})
    void unlockBoundaries(String scenario, long history, int required, Outcome expected) {
        assertThat(new UnlockRuleNode().apply(context(required, history, 1))).as(scenario).isEqualTo(expected);
    }

    @Test
    @Transactional
    void d05UnlimitedSkipsUpdate() {
        assertThat(stock.apply(context(0, 0, null))).isEqualTo(UNLIMITED);
        verifyNoInteractions(mapper);
    }

    @Test
    @Transactional
    void d06DeductsOnceEvenIfCalledAgain() {
        RuleTreeContext draw = context(10, 10, 1);
        when(mapper.deductStock(1002L, 5L)).thenReturn(1);
        assertThat(stock.apply(draw)).isEqualTo(STOCK_SUCCESS);
        assertThatThrownBy(() -> stock.apply(draw)).isInstanceOf(IllegalStateException.class);
        verify(mapper).deductStock(1002L, 5L);
        verifyNoMoreInteractions(mapper);
    }

    @Test
    @Transactional
    void d07ConfirmsSoldOutWithLockingRead() {
        when(mapper.selectRemainingStockForUpdate(1002L, 5L)).thenReturn(0);
        assertThat(stock.apply(context(0, 0, 1))).isEqualTo(SOLD_OUT);
        verify(mapper).deductStock(1002L, 5L);
        verify(mapper).selectRemainingStockForUpdate(1002L, 5L);
    }

    @Test
    @Transactional
    void d08DisabledIsNotSoldOut() {
        when(mapper.selectRemainingStockForUpdate(1002L, 5L)).thenReturn(null);
        assertThatThrownBy(() -> stock.apply(context(0, 0, 1)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("奖品状态异常");
    }

    @Test
    @Transactional
    void d09UnexpectedUpdateCountFails() {
        when(mapper.deductStock(1002L, 5L)).thenReturn(2);
        assertThatThrownBy(() -> stock.apply(context(0, 0, 1)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("行数异常");
    }

    @Test
    void d10LockedFallsBack() {
        RuleTreeContext draw = context(10, 9, 1);
        draw.completed(LOCKED);
        assertThat(new FallbackRuleNode().apply(draw)).isEqualTo(FALLBACK_DONE);
        assertThat(draw.result().getResultReason()).isEqualTo(NOT_UNLOCKED);
    }

    @Test
    void d11SoldOutFallsBack() {
        RuleTreeContext draw = context(10, 10, 0);
        draw.completed(SOLD_OUT);
        new FallbackRuleNode().apply(draw);
        assertThat(draw.result().getResultReason()).isEqualTo(OUT_OF_STOCK);
    }

    @Test
    void d12PreservesCandidateAndRequiresFailureReason() {
        RuleTreeContext draw = context(10, 9, 1);
        FallbackRuleNode fallback = new FallbackRuleNode();
        assertThatThrownBy(() -> fallback.apply(draw)).isInstanceOf(IllegalStateException.class);
        draw.completed(LOCKED);
        fallback.apply(draw);
        assertThat(draw.result().getCandidatePrize()).isSameAs(draw.candidate);
        assertThat(draw.result().getFinalPrize()).isSameAs(draw.fallback);
    }
}
