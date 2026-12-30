package com.lxy.marketing.service;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(200)
final class ConsumptionTierRule implements PreDrawRule {
    private final StrategyArmory armory;

    ConsumptionTierRule(StrategyArmory armory) {
        this.armory = armory;
    }

    @Override
    public Outcome apply(PreDrawContext context) {
        StrategyArmory.Snapshot snapshot = armory.assemble(context.strategyId, context.prizes, context.beforeQuery);
        ProbabilityTable table = snapshot.tableFor(context.consumedPoints);
        context.selectTable(table);
        return table.isEmpty() ? Outcome.EMPTY_POOL : Outcome.CONTINUE;
    }
}
