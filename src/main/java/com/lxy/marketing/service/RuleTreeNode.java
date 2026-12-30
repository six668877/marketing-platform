package com.lxy.marketing.service;

interface RuleTreeNode {
    enum Key {
        UNLOCK, STOCK, FALLBACK, END
    }

    // 每种结果只属于一个节点。例如库存节点不能返回 UNLOCKED。
    enum Outcome {
        UNLOCKED(Key.UNLOCK), LOCKED(Key.UNLOCK),
        STOCK_SUCCESS(Key.STOCK), UNLIMITED(Key.STOCK), SOLD_OUT(Key.STOCK),
        FALLBACK_DONE(Key.FALLBACK);

        final Key source;

        Outcome(Key source) {
            this.source = source;
        }
    }

    Key key();

    Outcome apply(RuleTreeContext context);
}
