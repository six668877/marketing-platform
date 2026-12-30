package com.lxy.marketing.service;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;

@Component
final class PreDrawRuleChain {
    private final List<PreDrawRule> rules;

    // Spring 注入所有规则。手动构造的测试实例也经过相同的排序和校验。
    PreDrawRuleChain(List<PreDrawRule> nodes) {
        TreeMap<Integer, PreDrawRule> ordered = new TreeMap<>();
        for (PreDrawRule rule : nodes) {
            Order order = ClassUtils.getUserClass(rule).getAnnotation(Order.class);
            if (order == null) {
                throw new IllegalArgumentException("前置规则缺少 @Order 标注");
            }
            if (ordered.putIfAbsent(order.value(), rule) != null) {
                throw new IllegalArgumentException("前置规则顺序重复：" + order.value());
            }
        }
        List<PreDrawRule> sorted = new ArrayList<>(ordered.values());
        if (sorted.isEmpty() || !(sorted.get(0) instanceof BlacklistRule)
                || !(sorted.get(sorted.size() - 1) instanceof ProbabilityDrawRule)
                || sorted.stream().noneMatch(ConsumptionTierRule.class::isInstance)) {
            throw new IllegalArgumentException("必须由黑名单规则开始，经过积分分档，以概率抽奖结束");
        }
        rules = Collections.unmodifiableList(sorted);
    }

    static PreDrawRuleChain defaults(StrategyArmory armory) {
        return new PreDrawRuleChain(Arrays.asList(
                new BlacklistRule(), new ConsumptionTierRule(armory), new ProbabilityDrawRule()));
    }

    PreDrawRule.Outcome execute(PreDrawContext context) {
        for (PreDrawRule rule : rules) {
            PreDrawRule.Outcome outcome = rule.apply(context);
            if (outcome == null) {
                throw new IllegalStateException("前置规则未返回执行结果");
            }
            if (outcome != PreDrawRule.Outcome.CONTINUE) {
                return outcome;
            }
        }
        throw new IllegalStateException("前置规则结束时未产生抽奖结果");
    }
}
