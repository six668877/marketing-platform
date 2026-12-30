package com.lxy.marketing.service;

import com.lxy.marketing.dto.LotteryRuleResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;

import java.util.function.LongUnaryOperator;

import static com.lxy.marketing.service.PreDrawRuleTest.pool;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class PreDrawRuleExtensionTest {
    @TestConfiguration
    static class ExtraRuleConfig {
        @Bean
        TestPoolGuardRule testPoolGuardRule() {
            return spy(new TestPoolGuardRule());
        }
    }

    // 仅此测试上下文注册该节点。它要求已经选出奖池，但尚未使用随机源。
    @Order(250)
    static class TestPoolGuardRule implements PreDrawRule {
        @Override
        public Outcome apply(PreDrawContext context) {
            if (context.selectedTable().totalWeight() > 5000) {
                throw new IllegalStateException("测试活动只允许总权重不超过 5000 的奖池");
            }
            return Outcome.CONTINUE;
        }
    }

    @Autowired
    private TestPoolGuardRule guard;
    @Autowired
    private PreDrawRuleChain chain;
    @Autowired
    private LotteryService service;

    @BeforeEach
    void clearCalls() {
        clearInvocations(guard);
    }

    @Test
    void c20SpringDiscoversTheExtraRuleInTheRealService() {
        assertThatThrownBy(() -> service.drawWithRules(1002L, false, 999, 10))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("测试活动");
        verify(guard).apply(any(PreDrawContext.class));
    }

    @Test
    void c21GuardStopsAfterTierSelectionAndBeforeRandomDraw() {
        LongUnaryOperator random = mock(LongUnaryOperator.class);
        PreDrawContext context = new PreDrawContext(1002L, false, 0, pool(), null, random);
        assertThatThrownBy(() -> chain.execute(context))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("测试活动");
        assertThat(context.selectedTable().totalWeight()).isEqualTo(10000);
        verify(guard).apply(context);
        verifyNoInteractions(random);
    }

    @Test
    void c22GuardAllowsMiddleAndHighTiers() {
        for (long points : new long[]{1000, 3000}) {
            PreDrawContext context = new PreDrawContext(1002L, false, points, pool(), null, bound -> 0);
            assertThat(chain.execute(context)).isEqualTo(PreDrawRule.Outcome.CANDIDATE_READY);
            verify(guard).apply(context);
            assertThat(context.candidatePrize().getId()).isEqualTo(points == 1000 ? 2L : 3L);
        }
    }

    @Test
    void c23BlacklistStopsBeforeGuard() {
        LotteryRuleResult result = service.drawWithRules(1002L, true, 0, 10);
        assertThat(result.getResultReason()).isEqualTo(LotteryRuleResult.ResultReason.BLACKLIST);
        assertThat(result.getCandidatePrize()).isNull();
        verifyNoInteractions(guard);
    }
}
