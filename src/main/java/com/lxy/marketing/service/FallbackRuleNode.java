package com.lxy.marketing.service;

import com.lxy.marketing.dto.LotteryRuleResult.ResultReason;
import org.springframework.stereotype.Component;

@Component
final class FallbackRuleNode implements RuleTreeNode {
    @Override
    public Key key() {
        return Key.FALLBACK;
    }

    @Override
    public Outcome apply(RuleTreeContext context) {
        if (context.previous() == Outcome.LOCKED) {
            context.useFallback(ResultReason.NOT_UNLOCKED);
        } else if (context.previous() == Outcome.SOLD_OUT) {
            context.useFallback(ResultReason.OUT_OF_STOCK);
        } else {
            throw new IllegalStateException("进入兜底节点时缺少合法的失败原因");
        }
        return Outcome.FALLBACK_DONE;
    }
}
