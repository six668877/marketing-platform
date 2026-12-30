package com.lxy.marketing.service;

import com.lxy.marketing.entity.LotteryPrize;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(300)
final class ProbabilityDrawRule implements PreDrawRule {
    @Override
    public Outcome apply(PreDrawContext context) {
        LotteryPrize candidate = WeightedPrizePicker.pick(context.prizes, context.selectedTable(), context.randomBelow);
        context.setCandidatePrize(candidate);
        return Outcome.CANDIDATE_READY;
    }
}
