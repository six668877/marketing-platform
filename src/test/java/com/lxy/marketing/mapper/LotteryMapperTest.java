package com.lxy.marketing.mapper;

import com.lxy.marketing.entity.LotteryPrize;
import com.lxy.marketing.entity.LotteryStrategy;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Transactional
class LotteryMapperTest {

    @Autowired
    private LotteryStrategyMapper strategyMapper;

    @Autowired
    private LotteryPrizeMapper prizeMapper;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void readsStrategyAndPrizesFromSeedData() {
        // 对照 sql/02_test_data.sql 中的日常福利奖池。
        LotteryStrategy strategy = strategyMapper.selectById(1002L);
        assertThat(strategy.getId()).isEqualTo(1002L);
        assertThat(strategy.getName()).isEqualTo("日常福利抽奖");
        assertThat(strategy.isEnabled()).isTrue();
        assertThat(strategy.getFallbackPrizeId()).isEqualTo(1L);
        assertThat(strategy.getCreatedAt()).isNotNull();
        assertThat(strategy.getUpdatedAt()).isNotNull();

        List<LotteryPrize> prizes = prizeMapper.selectEnabledByStrategyId(strategy.getId());
        assertThat(prizes).extracting(LotteryPrize::getId).containsExactly(1L, 2L, 3L, 4L, 5L);
        assertThat(prizes).allMatch(p -> p.isEnabled() && strategy.getId().equals(p.getStrategyId()));

        LotteryPrize points = prizes.get(0);
        assertThat(points.getType()).isEqualTo("POINTS");
        assertThat(points.getRewardMin()).isEqualTo(1);
        assertThat(points.getRewardMax()).isEqualTo(5);
        assertThat(points.getTotalStock()).isNull();
        assertThat(points.getRemainingStock()).isNull();

        LotteryPrize weeklyCard = prizes.get(3);
        assertThat(weeklyCard.getName()).isEqualTo("7 天会员体验卡");
        assertThat(weeklyCard.getWeight()).isEqualTo(400);
        assertThat(weeklyCard.getTotalStock()).isEqualTo(100);
        assertThat(weeklyCard.getUnlockCount()).isEqualTo(5);
        assertThat(weeklyCard.getSortOrder()).isEqualTo(4);
        assertThat(weeklyCard.getCreatedAt()).isNotNull();
        assertThat(weeklyCard.getUpdatedAt()).isNotNull();
    }

    @Test
    void deductsLastUnitOnlyOnce() {
        jdbc.update("UPDATE lottery_prize SET remaining_stock = 1 WHERE id = 2");
        assertThat(prizeMapper.deductStock(1002L, 2L)).isOne();
        assertThat(prizeMapper.deductStock(1002L, 2L)).isZero();
        assertThat(jdbc.queryForObject("SELECT remaining_stock FROM lottery_prize WHERE id = 2", Integer.class))
                .isZero();
    }

    @Test
    void skipsUnlimitedDisabledAndOtherStrategyPrizes() {
        jdbc.update("UPDATE lottery_prize SET remaining_stock = 3 WHERE id = 2");
        assertThat(prizeMapper.deductStock(1002L, 1L)).isZero();
        assertThat(prizeMapper.deductStock(999L, 2L)).isZero();
        jdbc.update("UPDATE lottery_prize SET enabled = 0 WHERE id = 2");
        assertThat(prizeMapper.deductStock(1002L, 2L)).isZero();
        assertThat(jdbc.queryForObject("SELECT remaining_stock FROM lottery_prize WHERE id = 2", Integer.class))
                .isEqualTo(3);
    }

    @Test
    void distinguishesMissingStrategyFromDisabledStrategy() {
        jdbc.update("INSERT INTO lottery_strategy (id, name, enabled, fallback_prize_id) " +
                "VALUES (-1, '已关闭的测试策略', 0, -11)");

        assertThat(strategyMapper.selectById(-2L)).isNull();
        LotteryStrategy disabled = strategyMapper.selectById(-1L);
        assertThat(disabled).isNotNull();
        assertThat(disabled.isEnabled()).isFalse();
        assertThat(prizeMapper.selectEnabledByStrategyId(-1L)).isEmpty();
    }

    @Test
    void filtersByStrategyAndEnabledFlagAndKeepsSoldOutPrizesInDisplayOrder() {
        jdbc.update("INSERT INTO lottery_strategy (id, name, enabled, fallback_prize_id) " +
                "VALUES (-1, '测试奖池', 1, -11), (-2, '其他奖池', 1, -21)");
        jdbc.update("INSERT INTO lottery_prize " +
                "(id, strategy_id, name, type, reward_min, reward_max, weight, " +
                "total_stock, remaining_stock, sort_order, enabled) VALUES " +
                "(-11, -1, '不限量', 'POINTS', 1, 5, 50, NULL, NULL, 1, 1), " +
                "(-12, -1, '已发完', 'POINTS', 3, 3, 30, 10, 0, 1, 1), " +
                "(-13, -1, '有库存', 'POINTS', 4, 4, 20, 10, 7, 2, 1), " +
                "(-14, -1, '已禁用', 'POINTS', 5, 5, 10, 10, 5, 0, 0), " +
                "(-21, -2, '其他策略', 'POINTS', 1, 1, 10, NULL, NULL, 0, 1)");

        List<LotteryPrize> prizes = prizeMapper.selectEnabledByStrategyId(-1L);
        assertThat(prizes).extracting(LotteryPrize::getId).containsExactly(-12L, -11L, -13L);
        assertThat(prizes).extracting(LotteryPrize::getRemainingStock).containsExactly(0, null, 7);
    }
}
