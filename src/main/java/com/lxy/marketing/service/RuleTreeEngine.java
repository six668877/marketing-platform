package com.lxy.marketing.service;

import com.lxy.marketing.dto.LotteryRuleResult;
import com.lxy.marketing.dto.LotteryRuleResult.ResultReason;
import com.lxy.marketing.entity.LotteryPrize;
import com.lxy.marketing.mapper.LotteryPrizeMapper;
import com.lxy.marketing.service.RuleTreeNode.Key;
import com.lxy.marketing.service.RuleTreeNode.Outcome;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;

@Component
final class RuleTreeEngine {
    private final RuleTreeDefinition ordinary = RuleTreeDefinition.ordinary();
    private final RuleTreeDefinition withUnlock = RuleTreeDefinition.withUnlock();
    private final EnumMap<Key, RuleTreeNode> nodes = new EnumMap<>(Key.class);

    RuleTreeEngine(List<RuleTreeNode> implementations) {
        for (RuleTreeNode node : implementations) {
            Key key = node.key();
            if (key == null || key == Key.END || nodes.putIfAbsent(key, node) != null) {
                throw new IllegalArgumentException("规则树节点非法或重复：" + key);
            }
        }
        for (Key key : Key.values()) {
            if (key != Key.END && !nodes.containsKey(key)) {
                throw new IllegalArgumentException("规则树缺少节点实现：" + key);
            }
        }
    }

    // 保留原有的手动构造入口。Spring 环境使用容器收集的节点和库存事务代理。
    static RuleTreeEngine defaults(LotteryPrizeMapper prizes) {
        return new RuleTreeEngine(Arrays.asList(new UnlockRuleNode(), new StockRuleNode(prizes),
                new FallbackRuleNode()));
    }

    private RuleTreeDefinition definition(LotteryPrize candidate) {
        return candidate.getUnlockCount() > 0 ? withUnlock : ordinary;
    }

    // 只读阶段在库存节点之前停止。此时 NORMAL 表示具备扣库存资格。
    LotteryRuleResult evaluate(Long strategyId, LotteryPrize candidate, LotteryPrize fallback, long historyCount) {
        RuleTreeContext context = new RuleTreeContext(strategyId, candidate, fallback, historyCount);
        RuleTreeDefinition tree = definition(candidate);
        return run(tree, tree.root, context, true);
    }

    // 事务阶段只从库存节点继续，不重抽，也不对已兜底的请求扣库存。
    LotteryRuleResult settle(Long strategyId, LotteryRuleResult evaluated, long historyCount) {
        if (evaluated.getResultReason() != ResultReason.NORMAL) {
            return evaluated;
        }
        LotteryPrize candidate = evaluated.getCandidatePrize();
        RuleTreeContext context = new RuleTreeContext(strategyId, candidate, evaluated.getFallbackPrize(), historyCount);
        return run(definition(candidate), Key.STOCK, context, false);
    }

    private LotteryRuleResult run(RuleTreeDefinition tree, Key current, RuleTreeContext context, boolean readOnly) {
        while (current != Key.END) {
            if (readOnly && current == Key.STOCK) {
                return context.result();
            }
            context.visit(current, tree.nodeCount());
            Outcome outcome = nodes.get(current).apply(context);
            current = tree.next(current, outcome);
            context.completed(outcome);
        }
        return context.result();
    }
}
