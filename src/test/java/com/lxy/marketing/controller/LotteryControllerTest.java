package com.lxy.marketing.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LotteryControllerTest {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    private ResultActions query(String strategyId) throws Exception {
        return mockMvc.perform(get("/api/lottery/strategies/{strategyId}", strategyId));
    }

    // 1002 使用初始化数据。1001 只在当前测试事务中使用，测试结束后回滚。
    private void addStrategy(boolean enabled) {
        jdbc.update("INSERT INTO lottery_strategy (id, name, enabled, fallback_prize_id) " +
                "VALUES (1001, '临时策略', ?, -11)", enabled);
    }

    @Test
    void t01_returnsStrategyAndFivePrizes() throws Exception {
        query("1002").andExpect(status().isOk())
                .andExpect(jsonPath("$.strategyId").value(1002))
                .andExpect(jsonPath("$.strategyName").value("日常福利抽奖"))
                .andExpect(jsonPath("$.prizes[*].prizeId", contains(1, 2, 3, 4, 5)))
                .andExpect(jsonPath("$.prizes[3].prizeName").value("7 天会员体验卡"))
                .andExpect(jsonPath("$.prizes[*].unlockCount", contains(0, 0, 0, 5, 10)));
    }

    @Test
    void t02_missingStrategyReturnsNotFound() throws Exception {
        query("999999").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("策略不存在"));
    }

    @Test
    void t03_disabledStrategyReturnsConflict() throws Exception {
        addStrategy(false);
        query("1001").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("策略已关闭"));
    }

    @Test
    void t04_strategyWithoutPrizesReturnsEmptyArray() throws Exception {
        addStrategy(true);
        query("1001").andExpect(status().isOk())
                .andExpect(jsonPath("$.prizes").isArray())
                .andExpect(jsonPath("$.prizes").isEmpty());
    }

    @Test
    void t05_excludesDisabledPrizes() throws Exception {
        jdbc.update("UPDATE lottery_prize SET enabled = 0 WHERE strategy_id = 1002 AND id = 3");
        query("1002").andExpect(status().isOk())
                .andExpect(jsonPath("$.prizes[*].prizeId", contains(1, 2, 4, 5)));
    }

    @Test
    void t06_keepsSoldOutPrizeVisible() throws Exception {
        jdbc.update("UPDATE lottery_prize SET remaining_stock = 0 WHERE strategy_id = 1002 AND id = 2");
        query("1002").andExpect(status().isOk())
                .andExpect(jsonPath("$.prizes[1].prizeId").value(2))
                .andExpect(jsonPath("$.prizes[1].soldOut").value(true))
                .andExpect(jsonPath("$.prizes[2].soldOut").value(false));
    }

    @Test
    void t07_unlimitedStockIsNotSoldOut() throws Exception {
        query("1002").andExpect(status().isOk())
                .andExpect(jsonPath("$.prizes[0].prizeId").value(1))
                .andExpect(jsonPath("$.prizes[0].soldOut").value(false));
    }

    @Test
    void t08_ordersByDisplayOrderThenPrizeId() throws Exception {
        jdbc.update("UPDATE lottery_prize SET sort_order = 0 WHERE strategy_id = 1002 AND id IN (4, 5)");
        query("1002").andExpect(status().isOk())
                .andExpect(jsonPath("$.prizes[*].prizeId", contains(4, 5, 1, 2, 3)));
    }

    @Test
    void t09_keepsPrizesOfDifferentStrategiesSeparate() throws Exception {
        addStrategy(true);
        jdbc.update("INSERT INTO lottery_prize (id, strategy_id, name, type, reward_min, reward_max, weight) " +
                "VALUES (-11, 1001, '临时积分奖', 'POINTS', 1, 2, 10)");
        query("1001").andExpect(status().isOk())
                .andExpect(jsonPath("$.prizes[*].prizeId", contains(-11)));
        query("1002").andExpect(status().isOk())
                .andExpect(jsonPath("$.prizes[*].prizeId", contains(1, 2, 3, 4, 5)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "abc", "9223372036854775808"})
    void t10_invalidStrategyIdReturnsBadRequest(String id) throws Exception {
        query(id).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("策略 ID 必须为正整数"));
    }

    @Test
    void t11_exposesOnlyDisplayFields() throws Exception {
        byte[] body = query("1002").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        JsonNode result = objectMapper.readTree(body);
        assertThat(result.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("strategyId", "strategyName", "prizes");
        for (JsonNode prize : result.get("prizes")) {
            assertThat(prize.fieldNames()).toIterable()
                    .containsExactlyInAnyOrder("prizeId", "prizeName", "unlockCount", "soldOut");
        }
    }

    @Test
    void t12_queryDoesNotChangeStockOrDrawRecords() throws Exception {
        String stockSql = "SELECT id, total_stock, remaining_stock FROM lottery_prize " +
                "WHERE strategy_id = 1002 ORDER BY id";
        String countSql = "SELECT COUNT(*) FROM lottery_record WHERE strategy_id = 1002";
        List<Map<String, Object>> stockBefore = jdbc.queryForList(stockSql);
        Long recordsBefore = jdbc.queryForObject(countSql, Long.class);

        query("1002").andExpect(status().isOk());

        assertThat(jdbc.queryForList(stockSql)).isEqualTo(stockBefore);
        assertThat(jdbc.queryForObject(countSql, Long.class)).isEqualTo(recordsBefore);
    }
}
