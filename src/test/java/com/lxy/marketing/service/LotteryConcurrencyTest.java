package com.lxy.marketing.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lxy.marketing.mapper.LotteryPrizeMapper;
import com.lxy.marketing.mapper.LotteryStrategyMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LotteryConcurrencyTest {
    private static final int THREADS = 100;
    private final String requestId = UUID.randomUUID().toString();
    private final TestRestTemplate http = new TestRestTemplate(new RestTemplateBuilder()
            .setConnectTimeout(Duration.ofSeconds(10)).setReadTimeout(Duration.ofSeconds(60)));
    @LocalServerPort
    private int port;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private TransactionTemplate transaction;
    @SpyBean
    private LotteryService rules;
    private boolean created;

    @BeforeEach
    void preparePools(@Autowired LotteryStrategyMapper strategies, @Autowired LotteryPrizeMapper prizes) {
        // 两个临时奖池一起提交。若主键已被占用，插入失败并回滚，不清理原有数据。
        transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO lottery_strategy (id, name, enabled, fallback_prize_id) VALUES " +
                    "(901, ?, 1, -9011), (902, ?, 1, -9021)", requestId, requestId);
            jdbc.update("INSERT INTO lottery_prize (id, strategy_id, name, type, reward_min, reward_max, " +
                    "weight, total_stock, remaining_stock, sort_order) VALUES " +
                    "(-9011, 901, '积分', 'POINTS', 1, 5, 1, NULL, NULL, 1), " +
                    "(-9012, 901, '周卡', 'MEMBERSHIP_DAYS', 7, 7, 1, 100, 100, 2), " +
                    "(-9021, 902, '积分', 'POINTS', 1, 5, 1, NULL, NULL, 1), " +
                    "(-9022, 902, '周卡', 'MEMBERSHIP_DAYS', 7, 7, 1, 100, 100, 2)");
        });
        created = true;
        // 固定随机数，所有请求都命中周卡。规则判断、SQL 和事务仍由真实代码执行。
        LotteryService fixedDraw = new LotteryService(strategies, prizes);
        doAnswer(call -> fixedDraw.drawWithRules(call.getArgument(0), call.getArgument(1),
                call.getArgument(2), call.getArgument(3), bound -> bound - 1))
                .when(rules).drawWithRules(anyLong(), anyBoolean(), anyLong(), anyLong());
    }

    @AfterEach
    void removePools() {
        if (created) {
            transaction.executeWithoutResult(status -> {
                jdbc.update("DELETE FROM lottery_record WHERE strategy_id IN (901, 902)");
                jdbc.update("DELETE FROM lottery_prize WHERE strategy_id IN (901, 902)");
                jdbc.update("DELETE FROM lottery_strategy WHERE id IN (901, 902) AND name = ?", requestId);
            });
        }
    }

    private ObjectNode request(String id, String user, long strategy) {
        return json.createObjectNode().put("requestId", id).put("userId", user).put("strategyId", strategy);
    }

    private List<ResponseEntity<JsonNode>> race(int count, IntFunction<ObjectNode> requests) throws Exception {
        String url = "http://127.0.0.1:" + port + "/api/lottery/draw";
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<JsonNode>>> tasks = new ArrayList<>();
        try {
            for (int i = 0; i < count; i++) {
                ObjectNode body = requests.apply(i);
                tasks.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return http.postForEntity(url, body, JsonNode.class);
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).as("所有客户端线程就绪").isTrue();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
            start.countDown();
            List<ResponseEntity<JsonNode>> responses = new ArrayList<>();
            for (Future<ResponseEntity<JsonNode>> task : tasks) {
                responses.add(task.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS));
            }
            return responses;
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(15, TimeUnit.SECONDS)).isTrue();
        }
    }

    private int stock(long prizeId) {
        return jdbc.queryForObject("SELECT remaining_stock FROM lottery_prize WHERE id = ?", Integer.class, prizeId);
    }

    private int recordCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM lottery_record WHERE strategy_id IN (901, 902)", Integer.class);
    }

    private List<JsonNode> successBodies(List<ResponseEntity<JsonNode>> responses) {
        assertThat(responses).hasSize(THREADS).allSatisfy(response -> {
            assertThat(response.getStatusCodeValue()).as("HTTP 响应 %s", response.getBody()).isEqualTo(200);
            assertThat(response.getBody().get("candidatePrizeId").asLong()).isEqualTo(-9012L);
        });
        return responses.stream().map(ResponseEntity::getBody).collect(Collectors.toList());
    }

    @Test
    void onlyOneOfHundredGetsTheLastUnit() throws Exception {
        jdbc.update("UPDATE lottery_prize SET remaining_stock = 1 WHERE id = -9012");
        int before = stock(-9012);
        assertThat(before).isOne();
        List<JsonNode> bodies = successBodies(race(THREADS, i -> request(requestId + "-" + i, "user" + i, 901)));
        int normal = 0;
        int fallback = 0;
        for (int i = 0; i < bodies.size(); i++) {
            JsonNode body = bodies.get(i);
            assertThat(body.get("requestId").asText()).isEqualTo(requestId + "-" + i);
            assertThat(body.get("userId").asText()).isEqualTo("user" + i);
            if ("NORMAL".equals(body.get("resultReason").asText())) {
                normal++;
                assertThat(body.get("finalPrizeId").asLong()).isEqualTo(-9012L);
                assertThat(body.get("rewardAmount").asInt()).isEqualTo(7);
            } else {
                fallback++;
                assertThat(body.get("resultReason").asText()).isEqualTo("OUT_OF_STOCK");
                assertThat(body.get("finalPrizeId").asLong()).isEqualTo(-9011L);
                assertThat(body.get("rewardAmount").asInt()).isBetween(1, 5);
            }
        }
        int rows = recordCount();
        int after = stock(-9012);
        assertThat(normal).isOne();
        assertThat(fallback).isEqualTo(99);
        assertThat(rows).isEqualTo(THREADS);
        assertThat(after).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM lottery_record WHERE strategy_id = 901 " +
                "AND final_prize_id = -9012 AND result_reason = 'NORMAL'", Integer.class)).isEqualTo(normal);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM lottery_record WHERE strategy_id = 901 " +
                "AND final_prize_id = -9011 AND result_reason = 'OUT_OF_STOCK'", Integer.class)).isEqualTo(fallback);
        System.out.printf("RACE last-unit HTTP200=%d normal=%d outOfStock=%d stock=%d->%d records=%d%n",
                bodies.size(), normal, fallback, before, after, rows);
    }

    @Test
    void hundredIdenticalRequestsConsumeOneUnit() throws Exception {
        int before = stock(-9012);
        List<JsonNode> bodies = successBodies(race(THREADS, i -> request(requestId, "same-user", 901)));
        long distinct = bodies.stream().distinct().count();
        int after = stock(-9012);
        int rows = recordCount();
        assertThat(distinct).isOne();
        JsonNode winner = bodies.get(0);
        assertThat(winner.get("requestId").asText()).isEqualTo(requestId);
        assertThat(winner.get("resultReason").asText()).isEqualTo("NORMAL");
        assertThat(winner.get("finalPrizeId").asLong()).isEqualTo(-9012L);
        assertThat(rows).isOne();
        assertThat(before).isEqualTo(100);
        assertThat(after).isEqualTo(99);
        assertThat(jdbc.queryForObject("SELECT final_prize_id FROM lottery_record WHERE request_id = ?",
                Long.class, requestId)).isEqualTo(-9012L);
        System.out.printf("RACE replay HTTP200=%d distinct=%d stock=%d->%d records=%d%n",
                bodies.size(), distinct, before, after, rows);
    }

    @Test
    void differentUsersCannotShareARequestId() throws Exception {
        checkConflict("different-user", request(requestId, "alice", 901), request(requestId, "bob", 901));
    }

    @Test
    void differentStrategiesCannotShareARequestId() throws Exception {
        checkConflict("different-strategy", request(requestId, "alice", 901), request(requestId, "alice", 902));
    }

    private void checkConflict(String scenario, ObjectNode first, ObjectNode second) throws Exception {
        List<ResponseEntity<JsonNode>> results = race(2, i -> i == 0 ? first : second);
        assertThat(results).extracting(ResponseEntity::getStatusCodeValue).containsExactlyInAnyOrder(200, 409);
        int winner = results.get(0).getStatusCodeValue() == 200 ? 0 : 1;
        ObjectNode expected = winner == 0 ? first : second;
        JsonNode success = results.get(winner).getBody();
        JsonNode conflict = results.get(1 - winner).getBody();
        assertThat(conflict.fieldNames()).toIterable().containsExactly("message");
        assertThat(conflict.get("message").asText()).isEqualTo("请求号已被其他用户或策略使用");
        assertThat(success.get("userId").asText()).isEqualTo(expected.get("userId").asText());
        long strategy = expected.get("strategyId").asLong();
        assertThat(success.get("strategyId").asLong()).isEqualTo(strategy);
        assertThat(success.get("resultReason").asText()).isEqualTo("NORMAL");
        int rows = recordCount();
        assertThat(rows).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM lottery_record WHERE request_id = ? " +
                "AND user_id = ? AND strategy_id = ?", Integer.class, requestId, expected.get("userId").asText(),
                strategy)).isOne();
        int stockA = stock(-9012);
        int stockB = stock(-9022);
        assertThat(stockA).isEqualTo(strategy == 901 ? 99 : 100);
        assertThat(stockB).isEqualTo(strategy == 902 ? 99 : 100);
        System.out.printf("RACE %s statuses=%d,%d stockA=%d stockB=%d records=%d%n", scenario,
                results.get(0).getStatusCodeValue(), results.get(1).getStatusCodeValue(), stockA, stockB, rows);
    }
}
