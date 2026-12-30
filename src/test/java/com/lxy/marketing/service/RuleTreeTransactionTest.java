package com.lxy.marketing.service;

import com.lxy.marketing.dto.LotteryRuleResult;
import com.lxy.marketing.entity.LotteryPrize;
import com.lxy.marketing.entity.LotteryRecord;
import com.lxy.marketing.mapper.LotteryRecordMapper;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.lxy.marketing.dto.LotteryRuleResult.ResultReason.*;
import static com.lxy.marketing.service.RuleTreeNodeTest.prize;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 测试方法本身不开事务，失败后从事务外检查库存是否真的恢复。
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class RuleTreeTransactionTest {
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TransactionTemplate tx;
    @Autowired
    private RuleTreeEngine engine;
    @Autowired
    private StockRuleNode stock;
    @Autowired
    private LotteryRecordMapper records;
    @Autowired
    private LotteryDrawService draws;

    private final String requestId = UUID.randomUUID().toString();
    private final LotteryPrize fallback = prize(1, 0, null);

    private int remaining() {
        return jdbc.queryForObject("SELECT remaining_stock FROM lottery_prize WHERE id = 2", Integer.class);
    }

    private LotteryRecord record(long prizeId, int amount) {
        LotteryRecord row = new LotteryRecord();
        row.setStrategyId(1002L);
        row.setRequestId(requestId);
        row.setUserId("tree-user");
        row.setCandidatePrizeId(prizeId);
        row.setFinalPrizeId(prizeId);
        row.setRewardAmount(amount);
        row.setResultReason("NORMAL");
        return row;
    }

    @Test
    void d32ReadOnlyEntryLeavesAllStockAndRecordsIntact(@Autowired LotteryService service) {
        String sql = "SELECT id, remaining_stock FROM lottery_prize ORDER BY id";
        String count = "SELECT COUNT(*) FROM lottery_record";
        List<Map<String, Object>> before = jdbc.queryForList(sql);
        Long rows = jdbc.queryForObject(count, Long.class);
        assertThat(service.drawWithRules(1002L, false, 3000, 10).getResultReason()).isEqualTo(NORMAL);
        assertThat(jdbc.queryForList(sql)).isEqualTo(before);
        assertThat(jdbc.queryForObject(count, Long.class)).isEqualTo(rows);
    }

    @Test
    void d33LockedDrawLeavesStockUntouched() {
        int before = remaining();
        tx.executeWithoutResult(status -> {
            LotteryRuleResult result = engine.evaluate(1002L, prize(2, 5, before), fallback, 4);
            assertThat(result.getResultReason()).isEqualTo(NOT_UNLOCKED);
            assertThat(engine.settle(1002L, result, 4)).isSameAs(result);
            assertThat(remaining()).isEqualTo(before);
            status.setRollbackOnly();
        });
        assertThat(remaining()).isEqualTo(before);
    }

    @Test
    void d34StockRequiresAnExistingWritableTransaction(@Autowired PlatformTransactionManager manager) {
        int before = remaining();
        RuleTreeContext context = new RuleTreeContext(1002L, prize(2, 0, before), fallback, 0);
        assertThat(AopUtils.isAopProxy(stock)).isTrue();
        assertThatThrownBy(() -> stock.apply(context)).isInstanceOf(IllegalTransactionStateException.class);
        TransactionTemplate readOnly = new TransactionTemplate(manager);
        readOnly.setReadOnly(true);
        assertThatThrownBy(() -> readOnly.executeWithoutResult(status -> stock.apply(context)))
                .isInstanceOf(IllegalTransactionStateException.class).hasMessageContaining("可写事务");
        assertThat(remaining()).isEqualTo(before);
    }

    private void deductAndCheck(int before) {
        LotteryRuleResult result = engine.evaluate(1002L, prize(2, 0, before), fallback, 0);
        assertThat(engine.settle(1002L, result, 0).getResultReason()).isEqualTo(NORMAL);
        assertThat(remaining()).isEqualTo(before - 1);
    }

    @Test
    void d35FailedInsertRollsBackObservedDeduction() {
        int before = remaining();
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            deductAndCheck(before);
            records.insert(record(2, 0));
        })).hasMessageContaining("chk_record_reward");
        assertThat(remaining()).isEqualTo(before);
        assertThat(records.selectByRequestId(requestId)).isNull();
        System.out.printf("D35 insert failure: stock %d -> %d -> %d%n", before, before - 1, remaining());
    }

    @Test
    void d36DuplicateRollsBackBeforeReplay() {
        // 已有并发用例负责制造同时查空的时序。此处单独证明失败事务内确实曾扣掉一份。
        int before = remaining();
        LotteryRecord winner = record(1, 4);
        records.insert(winner);
        try {
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                deductAndCheck(before);
                records.insert(record(2, 10));
            })).isInstanceOf(DuplicateKeyException.class);
            assertThat(remaining()).isEqualTo(before);
            LotteryRecord replay = draws.draw(requestId, winner.getUserId(), 1002L);
            assertThat(replay.getId()).isEqualTo(winner.getId());
            assertThat(replay.getFinalPrizeId()).isEqualTo(1L);
            assertThat(replay.getRewardAmount()).isEqualTo(4);
            System.out.printf("D36 duplicate: stock %d -> %d -> %d, replay=%d%n",
                    before, before - 1, remaining(), replay.getRewardAmount());
        } finally {
            jdbc.update("DELETE FROM lottery_record WHERE id = ? AND request_id = ?", winner.getId(), requestId);
        }
    }

    @Test
    void d37InvalidTransitionAfterDeductionRollsBack() {
        int before = remaining();
        RuleTreeNode brokenStock = new RuleTreeNode() {
            @Override
            public Key key() {
                return Key.STOCK;
            }

            @Override
            public Outcome apply(RuleTreeContext context) {
                assertThat(stock.apply(context)).isEqualTo(Outcome.STOCK_SUCCESS);
                assertThat(remaining()).isEqualTo(before - 1);
                return Outcome.UNLOCKED; // 故意返回不属于库存节点的结果。
            }
        };
        RuleTreeEngine brokenTree = new RuleTreeEngine(Arrays.asList(
                new UnlockRuleNode(), brokenStock, new FallbackRuleNode()));
        LotteryRuleResult result = brokenTree.evaluate(1002L, prize(2, 0, before), fallback, 0);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> brokenTree.settle(1002L, result, 0)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("非法跳转");
        assertThat(remaining()).isEqualTo(before);
        System.out.printf("D37 tree failure: stock %d -> %d -> %d%n", before, before - 1, remaining());
    }
}
