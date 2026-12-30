package com.lxy.marketing.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lxy.marketing.service.LotteryDrawService;
import com.lxy.marketing.service.LotteryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LotteryDrawControllerTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private JdbcTemplate jdbc;

    private final String requestId = UUID.randomUUID().toString();

    private ObjectNode request(String userId, long strategyId) {
        return json.createObjectNode().put("requestId", requestId).put("userId", userId).put("strategyId", strategyId);
    }

    private ResultActions draw(ObjectNode body) throws Exception {
        return mvc.perform(post("/api/lottery/draw").contentType(MediaType.APPLICATION_JSON).content(body.toString()));
    }

    @Test
    void ignoresClientSuppliedRulesAndReplaysExactlyTheSameResponse() throws Exception {
        ObjectNode body = request("U001", 1002).put("blacklisted", false).put("consumedPoints", 0)
                .put("historyCount", 100).put("finalPrizeId", 5);
        JsonNode first = json.readTree(draw(body).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray());
        assertThat(first.fieldNames()).toIterable().containsExactlyInAnyOrder("requestId", "userId", "strategyId",
                "candidatePrizeId", "finalPrizeId", "rewardAmount", "resultReason");
        assertThat(first.get("requestId").asText()).isEqualTo(requestId);
        assertThat(first.get("userId").asText()).isEqualTo("U001");
        assertThat(first.get("strategyId").asLong()).isEqualTo(1002);
        assertThat(first.get("candidatePrizeId").isNull()).isTrue();
        assertThat(first.get("finalPrizeId").asLong()).isEqualTo(1);
        assertThat(first.get("rewardAmount").asInt()).isBetween(1, 5);
        assertThat(first.get("resultReason").asText()).isEqualTo("BLACKLIST");

        JsonNode replay = json.readTree(draw(body).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray());
        assertThat(replay).isEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM lottery_record WHERE request_id = ?",
                Integer.class, requestId)).isOne();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{", "null", "{}", "{\"requestId\":\"x\",\"strategyId\":1002}",
            "{\"requestId\":123,\"userId\":\"u\",\"strategyId\":1002}",
            "{\"requestId\":\"x\",\"userId\":\"u\",\"strategyId\":9223372036854775808}"})
    void rejectsMalformedOrMissingFields(String body) throws Exception {
        mvc.perform(post("/api/lottery/draw").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").isString());
    }

    @Test
    void rejectsInvalidTypesAndBlankOrOversizedIds() throws Exception {
        String max = String.join("", Collections.nCopies(64, "a"));
        draw(request("U001", 1002).put("requestId", "  ")).andExpect(status().isBadRequest());
        draw(request("\t", 1002)).andExpect(status().isBadRequest());
        draw(request("U001", 1002).put("requestId", max + "x")).andExpect(status().isBadRequest());
        draw(request(max + "x", 1002)).andExpect(status().isBadRequest());
        draw(request("user", 0)).andExpect(status().isBadRequest());
        draw(request("user", -1)).andExpect(status().isBadRequest());
        draw(request("user", 1).put("strategyId", 1002.5)).andExpect(status().isBadRequest());
        draw(request("user", 1).put("strategyId", "1002")).andExpect(status().isBadRequest());
        draw(request(max, 1002).put("requestId", max)).andExpect(status().isOk());
    }

    @Test
    void missingStrategyReturns404() throws Exception {
        draw(request("U100", 1001)).andExpect(status().isNotFound());
    }

    @Test
    void disabledStrategyReturns409() throws Exception {
        jdbc.update("INSERT INTO lottery_strategy (id, name, enabled, fallback_prize_id) VALUES (1001, '临时', 0, -1)");
        draw(request("U100", 1001)).andExpect(status().isConflict());
    }

    @Test
    void missingFallbackReturns500() throws Exception {
        jdbc.update("INSERT INTO lottery_strategy (id, name, enabled, fallback_prize_id) VALUES (1001, '临时', 1, -1)");
        draw(request("U100", 1001)).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("抽奖服务内部错误"));
    }

    @Test
    void requestConflictDoesNotExposeAnotherDraw() throws Exception {
        draw(request("U001", 1002)).andExpect(status().isOk());
        draw(request("U002", 1002)).andExpect(status().isConflict()).andExpect(jsonPath("$.finalPrizeId").doesNotExist());
        draw(request("U001", 1001)).andExpect(status().isConflict()).andExpect(jsonPath("$.userId").doesNotExist());
    }

    @Test
    void transientLockFailureIsRetryableButIntegrityFailureIsNot() throws Exception {
        // 仅异常映射用替身，避免通过长时间占锁或破坏数据库制造异常。
        LotteryDrawService service = mock(LotteryDrawService.class);
        when(service.draw(requestId, "U100", 1002L))
                .thenThrow(new CannotAcquireLockException("lock detail"))
                .thenThrow(new DataIntegrityViolationException("SQL detail"));
        mvc = MockMvcBuilders.standaloneSetup(new LotteryController(mock(LotteryService.class), service)).build();
        draw(request("U100", 1002)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("服务暂时不可用，请稍后使用原请求号重试"));
        draw(request("U100", 1002)).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("抽奖服务内部错误"));
    }
}
