package com.lxy.marketing.service;

import com.lxy.marketing.dto.LotteryRuleResult;
import com.lxy.marketing.entity.LotteryRecord;
import com.lxy.marketing.mapper.LotteryPrizeMapper;
import com.lxy.marketing.mapper.LotteryRecordMapper;
import com.lxy.marketing.mapper.LotteryStrategyMapper;
import com.lxy.marketing.service.LotteryDrawService.RequestConflictException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

// 不在测试方法外包事务，确保能观察到真实的提交、回滚和事务外重查。
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class LotteryDrawServiceTest {
    @Autowired
    private LotteryDrawService draws;
    @Autowired
    private LotteryRecordMapper records;
    @Autowired
    private JdbcTemplate jdbc;
    @SpyBean
    private LotteryService rules;

    private final String requestId = UUID.randomUUID().toString();
    private final long strategyId = ThreadLocalRandom.current().nextLong(-1000000000L, -1000L);
    private final long fallbackId = strategyId;
    private final long prizeId = strategyId - 1;
    private Consumer<LotteryRuleResult> afterSelection = result -> { };
    private boolean created;

    @BeforeEach
    void preparePool(@Autowired LotteryStrategyMapper strategies, @Autowired LotteryPrizeMapper prizes) {
        jdbc.update("INSERT INTO lottery_strategy (id, name, enabled, fallback_prize_id) VALUES (?, ?, 1, ?)",
                strategyId, requestId, fallbackId);
        created = true;
        jdbc.update("INSERT INTO lottery_prize (id, strategy_id, name, type, reward_min, reward_max, weight, " +
                        "total_stock, remaining_stock, sort_order) VALUES " +
                        "(?, ?, '兜底积分', 'POINTS', 1, 5, 1, NULL, NULL, 1), " +
                        "(?, ?, '周卡', 'MEMBERSHIP_DAYS', 7, 7, 1, 2, 2, 2)",
                fallbackId, strategyId, prizeId, strategyId);

        // 使用真实规则和 Mapper，只固定随机数，让候选奖品稳定命中最后一项。
        LotteryService fixedDraw = new LotteryService(strategies, prizes);
        doAnswer(call -> {
            LotteryRuleResult result = fixedDraw.drawWithRules(call.getArgument(0), call.getArgument(1),
                    call.getArgument(2), call.getArgument(3), bound -> bound - 1);
            afterSelection.accept(result);
            return result;
        }).when(rules).drawWithRules(eq(strategyId), anyBoolean(), anyLong(), anyLong());
    }

    @AfterEach
    void cleanPool() {
        if (created) {
            jdbc.update("DELETE FROM lottery_record WHERE strategy_id = ? OR request_id = ?", strategyId, requestId);
            jdbc.update("DELETE FROM lottery_prize WHERE strategy_id = ?", strategyId);
            jdbc.update("DELETE FROM lottery_strategy WHERE id = ?", strategyId);
        }
    }

    private int stock() {
        return jdbc.queryForObject("SELECT remaining_stock FROM lottery_prize WHERE id = ?", Integer.class, prizeId);
    }

    @Test
    void successfulRetryReturnsSameRewardEvenAfterStrategyCloses() {
        LotteryRecord first = draws.draw(requestId, "U104", strategyId);
        assertThat(first.getCandidatePrizeId()).isEqualTo(prizeId);
        assertThat(first.getFinalPrizeId()).isEqualTo(prizeId);
        assertThat(first.getRewardAmount()).isEqualTo(7);
        assertThat(first.getResultReason()).isEqualTo("NORMAL");
        jdbc.update("UPDATE lottery_strategy SET enabled = 0 WHERE id = ?", strategyId);
        LotteryRecord retry = draws.draw(requestId, "U104", strategyId);
        assertThat(retry.getId()).isEqualTo(first.getId());
        assertThat(retry.getRewardAmount()).isEqualTo(first.getRewardAmount());
        assertThat(stock()).isOne();
        assertThat(records.countByUserIdAndStrategyId("U104", strategyId)).isOne();
        verify(rules, times(1)).drawWithRules(strategyId, false, 3000L, 0L);
    }

    @Test
    void onlyCompletedDrawsCountTowardsUnlock() {
        jdbc.update("UPDATE lottery_prize SET unlock_count = 1 WHERE id = ?", prizeId);
        LotteryRecord first = draws.draw(requestId, "U100", strategyId);
        assertThat(first.getResultReason()).isEqualTo("NOT_UNLOCKED");
        assertThat(first.getCandidatePrizeId()).isEqualTo(prizeId);
        assertThat(first.getFinalPrizeId()).isEqualTo(fallbackId);
        assertThat(stock()).isEqualTo(2);
        LotteryRecord second = draws.draw(requestId + "-2", "U100", strategyId);
        assertThat(second.getResultReason()).isEqualTo("NORMAL");
        assertThat(second.getFinalPrizeId()).isEqualTo(prizeId);
        assertThat(stock()).isOne();
        assertThat(records.countByUserIdAndStrategyId("U100", strategyId)).isEqualTo(2);
    }

    @Test
    void blacklistSkipsStockAndReplaysOriginalPoints() {
        LotteryRecord first = draws.draw(requestId, "U001", strategyId);
        assertThat(first.getResultReason()).isEqualTo("BLACKLIST");
        assertThat(first.getCandidatePrizeId()).isNull();
        assertThat(first.getFinalPrizeId()).isEqualTo(fallbackId);
        assertThat(first.getRewardAmount()).isBetween(1, 5);
        assertThat(draws.draw(requestId, "U001", strategyId).getRewardAmount()).isEqualTo(first.getRewardAmount());
        assertThat(stock()).isEqualTo(2);
        verify(rules).drawWithRules(strategyId, true, 5000L, 0L);
    }

    @Test
    void soldOutFallsBackWithoutChangingCandidate() {
        jdbc.update("UPDATE lottery_prize SET remaining_stock = 0 WHERE id = ?", prizeId);
        LotteryRecord result = draws.draw(requestId, "U100", strategyId);
        assertThat(result.getResultReason()).isEqualTo("OUT_OF_STOCK");
        assertThat(result.getCandidatePrizeId()).isEqualTo(prizeId);
        assertThat(result.getFinalPrizeId()).isEqualTo(fallbackId);
        assertThat(result.getRewardAmount()).isBetween(1, 5);
        assertThat(records.selectByRequestId(requestId).getResultReason()).isEqualTo("OUT_OF_STOCK");
        assertThat(stock()).isZero();
    }

    @Test
    void disablingPrizeDuringDrawDoesNotCountAsSoldOut() {
        afterSelection = result -> jdbc.update("UPDATE lottery_prize SET enabled = 0 WHERE id = ?", prizeId);
        assertThatThrownBy(() -> draws.draw(requestId, "U100", strategyId))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("奖品状态异常");
        assertThat(records.selectByRequestId(requestId)).isNull();
        assertThat(stock()).isEqualTo(2);
    }

    @Test
    void insertFailureRollsBackStock() {
        // 在规则返回后构造非法奖励，让真实 INSERT 触发 MySQL 的 CHECK 约束。
        afterSelection = result -> {
            result.getFinalPrize().setRewardMin(0);
            result.getFinalPrize().setRewardMax(0);
        };
        assertThatThrownBy(() -> draws.draw(requestId, "U100", strategyId))
                .hasMessageContaining("chk_record_reward");
        assertThat(stock()).isEqualTo(2);
        assertThat(records.selectByRequestId(requestId)).isNull();
    }

    @Test
    void rejectsDifferentUserOrStrategyOnInitialLookup() {
        draws.draw(requestId, "U100", strategyId);
        assertThatThrownBy(() -> draws.draw(requestId, "U101", strategyId))
                .isInstanceOf(RequestConflictException.class);
        assertThatThrownBy(() -> draws.draw(requestId, "U100", 1002L))
                .isInstanceOf(RequestConflictException.class);
        assertThat(stock()).isOne();
    }

    // 当前事务已查过历史、建立了快照。用另一条连接先提交同一请求，强制触发真实唯一键冲突。
    private void commitWinnerAfterLookup(String userId, long winnerStrategy, long winnerPrize) {
        afterSelection = result -> {
            LotteryRecord winner = new LotteryRecord();
            winner.setRequestId(requestId);
            winner.setUserId(userId);
            winner.setStrategyId(winnerStrategy);
            winner.setCandidatePrizeId(winnerPrize);
            winner.setFinalPrizeId(winnerPrize);
            winner.setRewardAmount(4);
            winner.setResultReason("NORMAL");
            try {
                CompletableFuture.runAsync(() -> records.insert(winner)).get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new AssertionError("竞争请求写入失败", e);
            }
        };
    }

    @Test
    void duplicateRollsBackDeductionThenReturnsCommittedWinner() {
        commitWinnerAfterLookup("U100", strategyId, fallbackId);
        LotteryRecord result = draws.draw(requestId, "U100", strategyId);
        assertThat(result.getId()).isEqualTo(records.selectByRequestId(requestId).getId());
        assertThat(result.getCandidatePrizeId()).isEqualTo(fallbackId);
        assertThat(result.getFinalPrizeId()).isEqualTo(fallbackId);
        assertThat(result.getRewardAmount()).isEqualTo(4);
        assertThat(records.countByUserIdAndStrategyId("U100", strategyId)).isOne();
        assertThat(stock()).isEqualTo(2);
    }

    @Test
    void rechecksUserAfterDuplicateRollback() {
        commitWinnerAfterLookup("U101", strategyId, fallbackId);
        assertThatThrownBy(() -> draws.draw(requestId, "U100", strategyId))
                .isInstanceOf(RequestConflictException.class);
        assertThat(records.selectByRequestId(requestId).getUserId()).isEqualTo("U101");
        assertThat(stock()).isEqualTo(2);
    }

    @Test
    void rechecksStrategyAfterDuplicateRollback() {
        commitWinnerAfterLookup("U100", 1002L, 1L);
        assertThatThrownBy(() -> draws.draw(requestId, "U100", strategyId))
                .isInstanceOf(RequestConflictException.class);
        assertThat(records.selectByRequestId(requestId).getStrategyId()).isEqualTo(1002L);
        assertThat(stock()).isEqualTo(2);
    }

    @Test
    void doesNotHideDuplicateWithoutMatchingRequest() {
        LotteryDrawTxService tx = mock(LotteryDrawTxService.class);
        DuplicateKeyException failure = new DuplicateKeyException("unexpected key");
        when(tx.draw(requestId, "U100", strategyId)).thenThrow(failure);
        LotteryDrawService service = new LotteryDrawService(records, tx);
        assertThatThrownBy(() -> service.draw(requestId, "U100", strategyId)).isSameAs(failure);
    }
}
