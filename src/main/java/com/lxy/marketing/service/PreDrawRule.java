package com.lxy.marketing.service;

/** 节点按类上的 @Order 排序，只负责抽取候选奖品之前的判断。 */
interface PreDrawRule {
    enum Outcome {
        CONTINUE, BLACKLIST, EMPTY_POOL, CANDIDATE_READY
    }

    Outcome apply(PreDrawContext context);
}
