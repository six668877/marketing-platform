package com.lxy.marketing.service;

import org.springframework.stereotype.Component;

@Component
final class UnlockRuleNode implements RuleTreeNode {
    @Override
    public Key key() {
        return Key.UNLOCK;
    }

    @Override
    public Outcome apply(RuleTreeContext context) {
        return context.locked() ? Outcome.LOCKED : Outcome.UNLOCKED;
    }
}
