package com.lxy.marketing.service;

import com.lxy.marketing.dto.LotteryRuleResult;
import com.lxy.marketing.entity.LotteryPrize;
import com.lxy.marketing.entity.LotteryStrategy;
import com.lxy.marketing.mapper.LotteryPrizeMapper;
import com.lxy.marketing.mapper.LotteryStrategyMapper;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.lxy.marketing.dto.LotteryRuleResult.ResultReason.*;
import static com.lxy.marketing.service.RuleTreeNode.Key.STOCK;
import static com.lxy.marketing.service.RuleTreeNode.Outcome.*;
import static com.lxy.marketing.service.RuleTreeNodeTest.prize;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.*;

class RuleTreeEngineTest {
    private final RuleTreeNode unlock = mock(RuleTreeNode.class, delegatesTo(new UnlockRuleNode()));
    private final RuleTreeNode stock = mock(RuleTreeNode.class);
    private final RuleTreeNode fallback = mock(RuleTreeNode.class, delegatesTo(new FallbackRuleNode()));
    private final RuleTreeEngine tree;
    private final LotteryPrize points = prize(1, 0, null);

    RuleTreeEngineTest() {
        when(stock.key()).thenReturn(STOCK);
        // 这里只验证路径。真实的条件扣减和事务边界在 RuleTreeTransactionTest 中检查。
        when(stock.apply(any())).thenAnswer(call -> {
            RuleTreeContext context = call.getArgument(0);
            Integer remaining = context.candidate.getRemainingStock();
            if (remaining == null) {
                return UNLIMITED;
            }
            if (remaining == 0) {
                return SOLD_OUT;
            }
            context.markStockDeducted();
            return STOCK_SUCCESS;
        });
        tree = new RuleTreeEngine(Arrays.asList(unlock, stock, fallback));
        clearInvocations(unlock, stock, fallback);
    }

    private LotteryRuleResult draw(LotteryPrize candidate, long history) {
        LotteryRuleResult result = tree.evaluate(1002L, candidate, points, history);
        return tree.settle(1002L, result, history);
    }

    @Test
    void d13OrdinarySkipsUnlock() {
        LotteryPrize ordinary = prize(2, 0, 1);
        LotteryRuleResult result = tree.evaluate(1002L, ordinary, points, 0);
        verifyNoInteractions(unlock, stock, fallback);
        assertThat(tree.settle(1002L, result, 0).getFinalPrize()).isSameAs(ordinary);
        verify(stock).apply(any());
        verifyNoInteractions(unlock, fallback);
    }

    @Test
    void d14UnlockPrecedesExactlyOneDeduction() {
        LotteryPrize candidate = prize(5, 10, 1);
        assertThat(draw(candidate, 10).getFinalPrize()).isSameAs(candidate);
        InOrder order = inOrder(unlock, stock);
        order.verify(unlock).apply(any());
        order.verify(stock).apply(any());
        verifyNoMoreInteractions(unlock, stock, fallback);
    }

    @Test
    void d15LockedSkipsStock() {
        LotteryRuleResult result = draw(prize(5, 10, 1), 9);
        assertThat(result.getResultReason()).isEqualTo(NOT_UNLOCKED);
        assertThat(result.getFinalPrize()).isSameAs(points);
        verify(fallback).apply(any());
        verifyNoInteractions(stock);
    }

    @Test
    void d16UnlockedButSoldOut() {
        LotteryRuleResult result = draw(prize(5, 10, 0), 10);
        assertThat(result.getResultReason()).isEqualTo(OUT_OF_STOCK);
        InOrder order = inOrder(unlock, stock, fallback);
        order.verify(unlock).apply(any());
        order.verify(stock).apply(any());
        order.verify(fallback).apply(any());
    }

    @Test
    void d17LockedTakesPriorityOverSoldOut() {
        assertThat(draw(prize(5, 10, 0), 9).getResultReason()).isEqualTo(NOT_UNLOCKED);
        verifyNoInteractions(stock);
    }

    private LotteryRuleResult drawHighTier(boolean blocked, List<LotteryPrize> prizes, long history) {
        LotteryStrategyMapper strategies = mock(LotteryStrategyMapper.class);
        LotteryPrizeMapper mapper = mock(LotteryPrizeMapper.class);
        LotteryStrategy strategy = new LotteryStrategy();
        strategy.setId(1002L);
        strategy.setEnabled(true);
        strategy.setFallbackPrizeId(1L);
        when(strategies.selectById(1002L)).thenReturn(strategy);
        when(mapper.selectEnabledByStrategyId(1002L)).thenReturn(prizes);
        StrategyArmory armory = new StrategyArmory();
        LotteryService service = new LotteryService(strategies, mapper, armory, PreDrawRuleChain.defaults(armory), tree);
        LotteryRuleResult result = service.drawWithRules(1002L, blocked, 5000, history, bound -> bound - 1);
        return tree.settle(1002L, result, history);
    }

    @Test
    void d18BlacklistBypassesTree() {
        LotteryRuleResult result = drawHighTier(true, Arrays.asList(points, prize(5, 10, 1)), 20);
        assertThat(result.getResultReason()).isEqualTo(BLACKLIST);
        verifyNoInteractions(unlock, stock, fallback);
    }

    @Test
    void d19EmptyPoolBypassesTree() {
        LotteryRuleResult result = drawHighTier(false, Collections.singletonList(points), 20);
        assertThat(result.getResultReason()).isEqualTo(EMPTY_POOL);
        verifyNoInteractions(unlock, stock, fallback);
    }

    @Test
    void d20WinningFallbackByChanceIsNormal() {
        LotteryRuleResult result = draw(points, 0);
        assertThat(result.getResultReason()).isEqualTo(NORMAL);
        assertThat(result.getCandidatePrize()).isSameAs(points);
        verifyNoInteractions(fallback);
    }

    @Test
    void d21HighSpendingStillRequiresUnlock() {
        LotteryRuleResult result = drawHighTier(false, Arrays.asList(points, prize(5, 10, 1)), 9);
        assertThat(result.getResultReason()).isEqualTo(NOT_UNLOCKED);
        verifyNoInteractions(stock);
    }

    @Test
    void d22HighSpendingStillRequiresStock() {
        LotteryRuleResult result = drawHighTier(false, Arrays.asList(points, prize(5, 10, 0)), 10);
        assertThat(result.getResultReason()).isEqualTo(OUT_OF_STOCK);
        assertThat(result.getFinalPrize()).isSameAs(points);
        verify(stock).apply(any());
    }

    @Test
    void d38SharedEngineKeepsConcurrentCandidatesAndFallbacksSeparate() throws Exception {
        int count = 100;
        ExecutorService workers = Executors.newFixedThreadPool(count);
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> results = new ArrayList<>();
        try {
            for (int i = 0; i < count; i++) {
                int index = i;
                results.add(workers.submit(() -> {
                    LotteryPrize candidate = prize(100 + index, index % 4 == 0 ? 0 : 5, index % 4 == 3 ? 0 : 1);
                    LotteryPrize ownFallback = prize(500 + index, 0, null);
                    long history = index % 4 == 2 ? 4 : 5;
                    ready.countDown();
                    start.await();
                    LotteryRuleResult evaluated = tree.evaluate(1002L, candidate, ownFallback, history);
                    LotteryRuleResult result = tree.settle(1002L, evaluated, history);
                    assertThat(result.getCandidatePrize()).isSameAs(candidate);
                    assertThat(result.getFallbackPrize()).isSameAs(ownFallback);
                    assertThat(result.getFinalPrize()).isSameAs(index % 4 < 2 ? candidate : ownFallback);
                    assertThat(result.getResultReason()).isEqualTo(index % 4 == 2 ? NOT_UNLOCKED
                            : index % 4 == 3 ? OUT_OF_STOCK : NORMAL);
                    return null;
                }));
            }
            assertThat(ready.await(20, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> result : results) {
                result.get(20, TimeUnit.SECONDS);
            }
            verify(stock, times(75)).apply(any());
            verify(fallback, times(50)).apply(any());
            System.out.println("D38 verified 100 contexts, 75 stock calls, 50 fallbacks");
        } finally {
            workers.shutdownNow();
            assertThat(workers.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }
}
