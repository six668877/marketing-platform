package com.lxy.marketing.service;

import com.lxy.marketing.service.RuleTreeDefinition.Edge;
import com.lxy.marketing.service.RuleTreeNode.Key;
import com.lxy.marketing.service.RuleTreeNode.Outcome;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.lxy.marketing.service.RuleTreeNode.Key.*;
import static com.lxy.marketing.service.RuleTreeNode.Outcome.*;
import static com.lxy.marketing.service.RuleTreeNodeTest.prize;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class RuleTreeValidationTest {
    private final List<Edge> edges = new ArrayList<>(Arrays.asList(
            new Edge(UNLOCKED, STOCK), new Edge(LOCKED, FALLBACK),
            new Edge(STOCK_SUCCESS, END), new Edge(UNLIMITED, END),
            new Edge(SOLD_OUT, FALLBACK), new Edge(FALLBACK_DONE, END)));

    private void redirect(Outcome outcome, Key target) {
        edges.removeIf(edge -> edge.outcome == outcome);
        edges.add(new Edge(outcome, target));
    }

    private void rejects(Key root, String error) {
        assertThatThrownBy(() -> new RuleTreeDefinition(root, edges))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(error);
    }

    @Test
    void d23MissingRoot() {
        edges.removeIf(edge -> edge.outcome.source == UNLOCK);
        rejects(UNLOCK, "根节点");
    }

    @Test
    void d24MissingTargetOrImplementation() {
        edges.removeIf(edge -> edge.outcome.source == FALLBACK);
        rejects(UNLOCK, "缺少目标节点");
        assertThatThrownBy(() -> new RuleTreeEngine(Arrays.asList(new UnlockRuleNode(), new FallbackRuleNode())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("缺少节点实现");
    }

    @Test
    void d25DuplicateNodesOrRoutes() {
        assertThatThrownBy(() -> new RuleTreeEngine(Arrays.asList(new UnlockRuleNode(), new UnlockRuleNode())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("重复");
        edges.add(new Edge(UNLOCKED, END));
        rejects(UNLOCK, "重复配置");
    }

    @Test
    void d26MissingBranch() {
        edges.removeIf(edge -> edge.outcome == SOLD_OUT);
        rejects(UNLOCK, "缺少分支");
    }

    @Test
    void d27CycleThroughSeveralNodes() {
        redirect(FALLBACK_DONE, UNLOCK);
        rejects(UNLOCK, "循环");
    }

    @Test
    void d28UnreachableUnlockNode() {
        rejects(STOCK, "不可达");
    }

    @Test
    void d29LockedCannotReachStock() {
        redirect(LOCKED, STOCK);
        rejects(UNLOCK, "解锁失败必须兜底");
    }

    @Test
    void d30StockSuccessCannotLoopOrFallBack() {
        redirect(STOCK_SUCCESS, STOCK);
        rejects(UNLOCK, "循环");
        redirect(STOCK_SUCCESS, FALLBACK);
        rejects(UNLOCK, "路径非法");
    }

    @Test
    void d31RejectsInvalidRuntimeResultsRepeatedVisitsAndExcessSteps() {
        RuleTreeNode broken = mock(RuleTreeNode.class);
        when(broken.key()).thenReturn(UNLOCK);
        when(broken.apply(any())).thenReturn(SOLD_OUT).thenReturn(null);
        RuleTreeNode stock = mock(RuleTreeNode.class);
        when(stock.key()).thenReturn(STOCK);
        RuleTreeEngine tree = new RuleTreeEngine(Arrays.asList(broken, stock, new FallbackRuleNode()));
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> tree.evaluate(1002L, prize(5, 10, 1), prize(1, 0, null), 9))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("非法跳转");
        }
        verify(stock, never()).apply(any());
        RuleTreeContext context = new RuleTreeContext(1002L, prize(5, 10, 1), prize(1, 0, null), 9);
        context.visit(UNLOCK, 1);
        assertThatThrownBy(() -> context.visit(UNLOCK, 1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> context.visit(STOCK, 1)).isInstanceOf(IllegalStateException.class);
        for (Outcome invalid : Arrays.asList(STOCK_SUCCESS, UNLIMITED, FALLBACK_DONE)) {
            assertThatThrownBy(() -> context.completed(invalid)).isInstanceOf(IllegalStateException.class);
        }
    }
}
