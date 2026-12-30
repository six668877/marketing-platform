package com.lxy.marketing.service;

import com.lxy.marketing.dto.LotteryRuleResult;
import com.lxy.marketing.entity.LotteryPrize;
import com.lxy.marketing.entity.LotteryStrategy;
import com.lxy.marketing.mapper.LotteryPrizeMapper;
import com.lxy.marketing.mapper.LotteryStrategyMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongUnaryOperator;

import static com.lxy.marketing.dto.LotteryRuleResult.ResultReason.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class LotteryRuleTest {
    private final LotteryStrategyMapper strategies = mock(LotteryStrategyMapper.class);
    private final LotteryPrizeMapper prizes = mock(LotteryPrizeMapper.class);
    private final LotteryService service = new LotteryService(strategies, prizes);
    private final LotteryPrize fallback = prize(1002, 1, 5000, 0);
    private final Set<String> blacklist = new HashSet<>(Arrays.asList("U001", "U002", "U003"));
    private final Map<String, Long> points = new HashMap<>();
    private final Map<String, Integer> history = new HashMap<>();

    @BeforeEach
    void setUp() {
        when(strategies.selectById(1002L)).thenReturn(strategy(1002, 1));
        when(prizes.selectEnabledByStrategyId(1002L)).thenReturn(Arrays.asList(
                fallback, prize(1002, 2, 3000, 0), prize(1002, 3, 1500, 0),
                prize(1002, 4, 400, 5), prize(1002, 5, 100, 10)));

        addUser("U001", 5000, 100);
        addUser("U100", 0, 0);
        addUser("U101", 999, 4);
        addUser("U102", 1000, 5);
        addUser("U103", 2999, 9);
        addUser("U104", 3000, 10);
        addUser("U105", 5000, 20);
        addUser("U106", 5000, 0);
    }

    private void addUser(String userId, long consumedPoints, int count) {
        points.put(userId, consumedPoints);
        history.put(userId + ":1002", count);
    }

    private static LotteryStrategy strategy(long id, long fallbackId) {
        LotteryStrategy strategy = new LotteryStrategy();
        strategy.setId(id);
        strategy.setEnabled(true);
        strategy.setFallbackPrizeId(fallbackId);
        return strategy;
    }

    private static LotteryPrize prize(long strategyId, long id, int weight, int unlockCount) {
        LotteryPrize prize = new LotteryPrize();
        prize.setStrategyId(strategyId);
        prize.setId(id);
        prize.setEnabled(true);
        prize.setWeight(weight);
        prize.setUnlockCount(unlockCount);
        return prize;
    }

    // 用户信息只在测试中模拟。未登记的用户默认不在黑名单，积分和历史次数均为零。
    private LotteryRuleResult draw(long strategyId, String userId, LongUnaryOperator randomBelow) {
        return service.drawWithRules(strategyId, blacklist.contains(userId), points.getOrDefault(userId, 0L),
                history.getOrDefault(userId + ":" + strategyId, 0), randomBelow);
    }

    private LotteryRuleResult drawOnce(String userId, long totalWeight, long ticket) {
        LongUnaryOperator random = mock(LongUnaryOperator.class);
        when(random.applyAsLong(totalWeight)).thenReturn(ticket);
        LotteryRuleResult result = draw(1002, userId, random);
        verify(random).applyAsLong(totalWeight);
        verifyNoMoreInteractions(random);
        return result;
    }

    private void assertNormal(LotteryRuleResult result, long id) {
        assertThat(result.getCandidatePrize().getId()).isEqualTo(id);
        assertThat(result.getFinalPrize()).isSameAs(result.getCandidatePrize());
        assertThat(result.getResultReason()).isEqualTo(NORMAL);
    }

    private void assertLocked(LotteryRuleResult result, long id) {
        assertThat(result.getCandidatePrize().getId()).isEqualTo(id);
        assertThat(result.getFinalPrize()).isSameAs(fallback);
        assertThat(result.getResultReason()).isEqualTo(NOT_UNLOCKED);
    }

    @Test
    void r01OrdinaryUserReceivesCandidate() {
        assertNormal(drawOnce("U100", 10000, 5000), 2);
    }

    @Test
    void r02BlacklistedUserGetsFallback() {
        LotteryRuleResult result = draw(1002, "U002", bound -> 0);
        assertThat(result.getCandidatePrize()).isNull();
        assertThat(result.getFinalPrize()).isSameAs(fallback);
        assertThat(result.getResultReason()).isEqualTo(BLACKLIST);
    }

    @Test
    void r03BlacklistOverridesHighSpendingAndUnlocks() {
        LotteryRuleResult result = draw(1002, "U001", bound -> bound - 1);
        assertThat(result.getResultReason()).isEqualTo(BLACKLIST);
        assertThat(result.getFinalPrize()).isSameAs(fallback);
    }

    @Test
    void r04BlacklistSkipsRandomDraw() {
        LongUnaryOperator random = mock(LongUnaryOperator.class);
        draw(1002, "U003", random);
        verifyNoInteractions(random);
    }

    @Test
    void r05At999PointsAllPrizesRemain() {
        assertNormal(drawOnce("U101", 10000, 0), 1);
        assertNormal(drawOnce("U101", 10000, 5000), 2);
        assertNormal(drawOnce("U101", 10000, 8000), 3);
        assertLocked(drawOnce("U101", 10000, 9500), 4);
        assertLocked(drawOnce("U101", 10000, 9900), 5);
    }

    @Test
    void r06At1000PointsPrizesTwoThroughFiveRemain() {
        assertNormal(drawOnce("U102", 5000, 0), 2);
        assertNormal(drawOnce("U102", 5000, 3000), 3);
        assertNormal(drawOnce("U102", 5000, 4500), 4);
        assertLocked(drawOnce("U102", 5000, 4900), 5);
    }

    @Test
    void r07At2999PointsStillInMiddleTier() {
        assertNormal(drawOnce("U103", 5000, 2999), 2);
        assertNormal(drawOnce("U103", 5000, 4499), 3);
        assertNormal(drawOnce("U103", 5000, 4899), 4);
        assertLocked(drawOnce("U103", 5000, 4999), 5);
    }

    @Test
    void r08At3000PointsPrizesThreeThroughFiveRemain() {
        assertNormal(drawOnce("U104", 2000, 0), 3);
        assertNormal(drawOnce("U104", 2000, 1500), 4);
        assertNormal(drawOnce("U104", 2000, 1900), 5);
    }

    @Test
    void r09MiddleTierUses5000AndExcludesUnlistedPrizes() {
        when(prizes.selectEnabledByStrategyId(1002L)).thenReturn(Arrays.asList(fallback,
                prize(1002, 6, 900, 0), prize(1002, 2, 3000, 0), prize(1002, 3, 1500, 0),
                prize(1002, 4, 400, 5), prize(1002, 5, 100, 10)));
        assertLocked(drawOnce("U102", 5000, 4999), 5);
    }

    @Test
    void r10HighTierUses2000WithoutChangingOriginalPool() {
        assertNormal(drawOnce("U105", 2000, 1999), 5);
        assertNormal(drawOnce("U100", 10000, 4999), 1);
    }

    @Test
    void r11FourPriorDrawsDoNotUnlockWeeklyCard() {
        assertLocked(drawOnce("U101", 10000, 9899), 4);
    }

    @Test
    void r12FivePriorDrawsUnlockWeeklyCard() {
        assertNormal(drawOnce("U102", 5000, 4500), 4);
    }

    @Test
    void r13NinePriorDrawsDoNotUnlockMonthlyCard() {
        assertLocked(drawOnce("U103", 5000, 4900), 5);
    }

    @Test
    void r14TenPriorDrawsUnlockMonthlyCard() {
        assertNormal(drawOnce("U104", 2000, 1900), 5);
    }

    @Test
    void r15HighSpendingCannotBypassUnlockCount() {
        assertLocked(drawOnce("U106", 2000, 1999), 5);
    }

    @Test
    void r16HighSpendingWithEnoughHistoryKeepsPrize() {
        assertNormal(drawOnce("U105", 2000, 1999), 5);
    }

    @Test
    void r17FilteredOutPrizeStillServesAsFallback() {
        assertLocked(drawOnce("U106", 2000, 1500), 4);
    }

    @Test
    void r18MissingOrForeignFallbackIsInvalidEvenForBlacklist() {
        when(prizes.selectEnabledByStrategyId(1002L)).thenReturn(Collections.emptyList());
        assertThatThrownBy(() -> draw(1002, "U001", bound -> 0)).isInstanceOf(IllegalStateException.class);
        when(prizes.selectEnabledByStrategyId(1002L)).thenReturn(Collections.singletonList(prize(2001, 1, 1, 0)));
        assertThatThrownBy(() -> draw(1002, "U100", bound -> 0)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void r19DisabledFallbackIsInvalid() {
        fallback.setEnabled(false);
        assertThatThrownBy(() -> draw(1002, "U100", bound -> 5000)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void r20LockedOrLimitedFallbackIsInvalid() {
        fallback.setUnlockCount(1);
        assertThatThrownBy(() -> draw(1002, "U100", bound -> 0)).isInstanceOf(IllegalStateException.class);
        fallback.setUnlockCount(0);
        fallback.setTotalStock(10);
        fallback.setRemainingStock(10);
        assertThatThrownBy(() -> draw(1002, "U100", bound -> 0)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void r21EmptyFilteredPoolFallsBackWithoutDrawing() {
        when(prizes.selectEnabledByStrategyId(1002L)).thenReturn(Collections.singletonList(fallback));
        LongUnaryOperator random = mock(LongUnaryOperator.class);
        LotteryRuleResult result = draw(1002, "U104", random);
        verifyNoInteractions(random);
        assertThat(result.getCandidatePrize()).isNull();
        assertThat(result.getFinalPrize()).isSameAs(fallback);
        assertThat(result.getResultReason()).isEqualTo(EMPTY_POOL);
    }

    @Test
    void r22WinningFallbackByChanceIsNormal() {
        assertNormal(drawOnce("U100", 10000, 0), 1);
    }

    @Test
    void r23UnknownUserDefaultsToOrdinaryWithNoHistory() {
        assertNormal(drawOnce("unknown", 10000, 5000), 2);
        assertLocked(drawOnce("unknown", 10000, 9999), 5);
    }

    @Test
    void r24HistoryIsScopedToUserAndStrategy() {
        when(strategies.selectById(2001L)).thenReturn(strategy(2001, 6));
        when(prizes.selectEnabledByStrategyId(2001L)).thenReturn(Arrays.asList(
                prize(2001, 6, 1, 0), prize(2001, 7, 1, 10)));
        assertNormal(drawOnce("U104", 2000, 1999), 5);
        LotteryRuleResult result = draw(2001, "U104", bound -> 1);
        assertThat(result.getCandidatePrize().getId()).isEqualTo(7L);
        assertThat(result.getFinalPrize().getId()).isEqualTo(6L);
        assertThat(result.getResultReason()).isEqualTo(NOT_UNLOCKED);
    }

    @Test
    void r25RejectsNegativePointsOrHistory() {
        assertThatThrownBy(() -> service.drawWithRules(1002L, false, -1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.drawWithRules(1002L, false, 0, -1))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(strategies, prizes);
    }

    @Test
    @Transactional
    void r26RulesLeaveStockAndRecordsUnchanged(@Autowired LotteryService realService, @Autowired JdbcTemplate jdbc) {
        String stockSql = "SELECT id, total_stock, remaining_stock FROM lottery_prize ORDER BY id";
        String countSql = "SELECT COUNT(*) FROM lottery_record";
        List<Map<String, Object>> stockBefore = jdbc.queryForList(stockSql);
        Long countBefore = jdbc.queryForObject(countSql, Long.class);

        // 高档位且已全部解锁，随机命中任一奖品都应正常返回。
        assertThat(realService.drawWithRules(1002L, false, 3000, 10).getResultReason()).isEqualTo(NORMAL);
        assertThat(realService.drawWithRules(1002L, true, 3000, 10).getResultReason()).isEqualTo(BLACKLIST);
        assertThat(jdbc.queryForList(stockSql)).isEqualTo(stockBefore);
        assertThat(jdbc.queryForObject(countSql, Long.class)).isEqualTo(countBefore);
    }

    @Test
    void r27OtherStrategiesKeepTheirFullPool() {
        when(strategies.selectById(2001L)).thenReturn(strategy(2001, 6));
        when(prizes.selectEnabledByStrategyId(2001L)).thenReturn(Arrays.asList(
                prize(2001, 6, 20, 0), prize(2001, 7, 80, 0)));
        assertNormal(draw(2001, "U105", bound -> {
            assertThat(bound).isEqualTo(100L);
            return 20;
        }), 7);
    }
}
