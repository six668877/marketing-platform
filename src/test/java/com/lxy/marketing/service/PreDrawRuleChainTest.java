package com.lxy.marketing.service;

import com.lxy.marketing.dto.LotteryRuleResult;
import com.lxy.marketing.entity.LotteryPrize;
import com.lxy.marketing.entity.LotteryRecord;
import com.lxy.marketing.entity.LotteryStrategy;
import com.lxy.marketing.mapper.LotteryPrizeMapper;
import com.lxy.marketing.mapper.LotteryStrategyMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import java.util.function.LongUnaryOperator;

import static com.lxy.marketing.dto.LotteryRuleResult.ResultReason.*;
import static com.lxy.marketing.service.PreDrawRuleTest.pool;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class PreDrawRuleChainTest {
    @Autowired
    private PreDrawRuleChain chain;
    @Autowired
    private StrategyArmory armory;

    // 并发用例共享 Spring 的真实节点，只替换查库，避免把连接池等待当成节点状态污染。
    private LotteryService serviceWithFixedPool() {
        LotteryStrategyMapper strategies = mock(LotteryStrategyMapper.class);
        LotteryPrizeMapper prizes = mock(LotteryPrizeMapper.class);
        LotteryStrategy strategy = new LotteryStrategy();
        strategy.setId(1002L);
        strategy.setEnabled(true);
        strategy.setFallbackPrizeId(1L);
        when(strategies.selectById(1002L)).thenReturn(strategy);
        when(prizes.selectEnabledByStrategyId(1002L)).thenAnswer(call -> {
            List<LotteryPrize> prizesForRequest = pool();
            prizesForRequest.get(4).setUnlockCount(10);
            return prizesForRequest;
        });
        return new LotteryService(strategies, prizes, armory, chain);
    }

    @Test
    void c11SortsShuffledNodesAndDetachesFromInputList() {
        List<PreDrawRule> nodes = new ArrayList<>(Arrays.asList(new ProbabilityDrawRule(),
                new ConsumptionTierRule(armory), new BlacklistRule()));
        PreDrawRuleChain sorted = new PreDrawRuleChain(nodes);
        nodes.clear();
        PreDrawContext context = new PreDrawContext(1002L, false, 1000, pool(), armory.current(1002L), bound -> {
            assertThat(bound).isEqualTo(5000);
            return 0;
        });
        assertThat(sorted.execute(context)).isEqualTo(PreDrawRule.Outcome.CANDIDATE_READY);
        assertThat(context.candidatePrize().getId()).isEqualTo(2L);
    }

    @Test
    void c12BlacklistSkipsAssemblyAndDrawing() {
        StrategyArmory fresh = new StrategyArmory();
        LongUnaryOperator random = mock(LongUnaryOperator.class);
        PreDrawContext context = new PreDrawContext(1002L, true, 5000, pool(), null, random);
        assertThat(PreDrawRuleChain.defaults(fresh).execute(context)).isEqualTo(PreDrawRule.Outcome.BLACKLIST);
        assertThat(fresh.current(1002L)).isNull();
        verifyNoInteractions(random);
    }

    @Test
    void c13EmptyPoolSkipsRandomSource() {
        LongUnaryOperator random = mock(LongUnaryOperator.class);
        PreDrawContext context = new PreDrawContext(1002L, false, 3000,
                Collections.singletonList(pool().get(0)), armory.current(1002L), random);
        assertThat(chain.execute(context)).isEqualTo(PreDrawRule.Outcome.EMPTY_POOL);
        verifyNoInteractions(random);
    }

    @Test
    void c14DrawsExactlyOnce() {
        LongUnaryOperator random = mock(LongUnaryOperator.class);
        when(random.applyAsLong(2000L)).thenReturn(1500L);
        LotteryRuleResult result = serviceWithFixedPool().drawWithRules(1002L, false, 3000, 20, random);
        assertThat(result.getCandidatePrize().getId()).isEqualTo(4L);
        assertThat(result.getResultReason()).isEqualTo(NORMAL);
        verify(random).applyAsLong(2000L);
        verifyNoMoreInteractions(random);
    }

    @Test
    void c15HighSpendingStillRequiresUnlock() {
        LotteryRuleResult result = serviceWithFixedPool().drawWithRules(1002L, false, 5000, 9, bound -> 1999);
        assertThat(result.getResultReason()).isEqualTo(NOT_UNLOCKED);
        assertThat(result.getCandidatePrize().getId()).isEqualTo(5L);
        assertThat(result.getFinalPrize().getId()).isEqualTo(1L);
    }

    @Test
    @Transactional
    void c16HighSpendingStillRequiresStock(@Autowired JdbcTemplate jdbc, @Autowired LotteryDrawService draws) {
        // 仅在本事务内让高档池只剩一件已售罄的奖品，确保真实随机源也只能抽中它。
        jdbc.update("UPDATE lottery_prize SET enabled = 0 WHERE strategy_id = 1002 AND id IN (4, 5)");
        jdbc.update("UPDATE lottery_prize SET remaining_stock = 0 WHERE strategy_id = 1002 AND id = 3");
        String requestId = UUID.randomUUID().toString();
        LotteryRecord record = draws.draw(requestId, "U104", 1002L);
        assertThat(record.getCandidatePrizeId()).isEqualTo(3L);
        assertThat(record.getFinalPrizeId()).isEqualTo(1L);
        assertThat(record.getRewardAmount()).isBetween(1, 5);
        assertThat(jdbc.queryForObject("SELECT result_reason FROM lottery_record WHERE request_id = ?",
                String.class, requestId)).isEqualTo("OUT_OF_STOCK");
        assertThat(jdbc.queryForObject("SELECT remaining_stock FROM lottery_prize WHERE id = 3", Integer.class))
                .isZero();
    }

    @Test
    void c17WinningFallbackByChanceIsNormal() {
        LotteryRuleResult result = serviceWithFixedPool().drawWithRules(1002L, false, 0, 0, bound -> 0);
        assertThat(result.getResultReason()).isEqualTo(NORMAL);
        assertThat(result.getCandidatePrize()).isSameAs(result.getFallbackPrize());
    }

    @Test
    void c18RejectsEveryMissingRequiredNode() {
        List<PreDrawRule> complete = Arrays.asList(new BlacklistRule(),
                new ConsumptionTierRule(armory), new ProbabilityDrawRule());
        for (PreDrawRule node : complete) {
            List<PreDrawRule> incomplete = new ArrayList<>(complete);
            incomplete.remove(node);
            assertThatThrownBy(() -> new PreDrawRuleChain(incomplete)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Order(50)
    private static class TooEarly implements PreDrawRule {
        public Outcome apply(PreDrawContext context) {
            return Outcome.CONTINUE;
        }
    }

    @Order(350)
    private static class TooLate extends TooEarly {
    }

    @Test
    void c19RejectsDuplicateMissingOrOutOfRangeOrders() {
        PreDrawRule unordered = context -> PreDrawRule.Outcome.CONTINUE;
        for (PreDrawRule extra : Arrays.asList(new BlacklistRule(), new TooEarly(), new TooLate(), unordered)) {
            assertThatThrownBy(() -> new PreDrawRuleChain(Arrays.asList(new BlacklistRule(),
                    new ConsumptionTierRule(armory), new ProbabilityDrawRule(), extra)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void c24IsolatesFourGroupsAcrossOneHundredThreads() throws Exception {
        LotteryService service = serviceWithFixedPool();
        long[] points = {5000, 999, 1000, 3000};
        long[] bounds = {0, 10000, 5000, 2000};
        int[] counts = new int[4];
        runTogether(i -> {
            int group = i % 4;
            LotteryRuleResult result = service.drawWithRules(1002L, group == 0, points[group], 10, bound -> {
                assertThat(bound).isEqualTo(bounds[group]);
                return 0;
            });
            if (group == 0) {
                assertThat(result.getResultReason()).isEqualTo(BLACKLIST);
                assertThat(result.getCandidatePrize()).isNull();
                assertThat(result.getFinalPrize().getId()).isEqualTo(1L);
            } else {
                assertThat(result.getResultReason()).isEqualTo(NORMAL);
                assertThat(result.getCandidatePrize().getId()).isEqualTo((long) group);
                assertThat(result.getFinalPrize()).isSameAs(result.getCandidatePrize());
            }
            synchronized (counts) {
                counts[group]++;
            }
        });
        assertThat(counts).containsExactly(25, 25, 25, 25);
        System.out.println("C24 verified [blacklist, ordinary, middle, high]=" + Arrays.toString(counts));
    }

    @Test
    void c25EachThreadUsesItsOwnRandomSourceOnce() throws Exception {
        LotteryService service = serviceWithFixedPool();
        long[] tickets = {0, 5000, 8000, 9500, 9900};
        runTogether(i -> {
            Thread owner = Thread.currentThread();
            AtomicInteger calls = new AtomicInteger();
            int index = i % tickets.length;
            LotteryRuleResult result = service.drawWithRules(1002L, false, 0, 10, bound -> {
                assertThat(Thread.currentThread()).isSameAs(owner);
                assertThat(bound).isEqualTo(10000);
                calls.incrementAndGet();
                return tickets[index];
            });
            assertThat(calls.get()).isOne();
            assertThat(result.getFinalPrize().getId()).isEqualTo(index + 1L);
        });
        System.out.println("C25 verified 100 independent random sources");
    }

    private void runTogether(IntConsumer action) throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(100);
        CountDownLatch ready = new CountDownLatch(100);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < 100; i++) {
                int index = i;
                futures.add(workers.submit(() -> {
                    ready.countDown();
                    start.await();
                    action.accept(index);
                    return null;
                }));
            }
            assertThat(ready.await(20, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> future : futures) {
                future.get(20, TimeUnit.SECONDS);
            }
        } finally {
            workers.shutdownNow();
            assertThat(workers.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void c26DefaultConstructorAndSpringChainAgree(@Autowired LotteryStrategyMapper strategies,
                                                   @Autowired LotteryPrizeMapper prizes) {
        LotteryService manual = new LotteryService(strategies, prizes);
        LotteryService injected = new LotteryService(strategies, prizes, armory, chain);
        for (long points : new long[]{999, 1000, 2999, 3000}) {
            LotteryRuleResult expected = manual.drawWithRules(1002L, false, points, 9, bound -> bound - 1);
            LotteryRuleResult actual = injected.drawWithRules(1002L, false, points, 9, bound -> bound - 1);
            assertThat(actual).usingRecursiveComparison().isEqualTo(expected);
        }
    }
}
