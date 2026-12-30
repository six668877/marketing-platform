package com.lxy.marketing.service;

import org.springframework.stereotype.Service;

/** 用户账户接入前的模拟数据。历史抽奖次数由抽奖记录表提供。 */
@Service
public class MockUserService {
    public boolean isBlacklisted(String userId) {
        return "U001".equals(userId) || "U002".equals(userId) || "U003".equals(userId);
    }

    public long getConsumedPoints(String userId) {
        switch (userId) {
            case "U101":
                return 999;
            case "U102":
                return 1000;
            case "U103":
                return 2999;
            case "U104":
                return 3000;
            case "U001":
            case "U105":
                return 5000;
            default:
                return 0;
        }
    }
}
