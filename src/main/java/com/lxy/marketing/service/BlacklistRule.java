package com.lxy.marketing.service;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(100)
final class BlacklistRule implements PreDrawRule {
    @Override
    public Outcome apply(PreDrawContext context) {
        return context.blacklisted ? Outcome.BLACKLIST : Outcome.CONTINUE;
    }
}
