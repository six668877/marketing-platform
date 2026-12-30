package com.lxy.marketing.service;

import com.lxy.marketing.entity.LotteryRecord;
import com.lxy.marketing.mapper.LotteryRecordMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

@Service
public class LotteryDrawService {
    private final LotteryRecordMapper records;
    private final LotteryDrawTxService drawTxService;

    public LotteryDrawService(LotteryRecordMapper records, LotteryDrawTxService drawTxService) {
        this.records = records;
        this.drawTxService = drawTxService;
    }

    // 入口保持无事务，让两次查询各用独立的 MyBatis 会话，避免重查命中第一次的空结果。
    public LotteryRecord draw(String requestId, String userId, Long strategyId) {
        LotteryRecord existing = records.selectByRequestId(requestId);
        if (existing != null) {
            return checkOwner(existing, userId, strategyId);
        }

        try {
            return drawTxService.draw(requestId, userId, strategyId);
        } catch (DuplicateKeyException conflict) {
            // 此时 Spring 已回滚本次扣减。只有确实查到同一请求才可复用结果。
            LotteryRecord winner = records.selectByRequestId(requestId);
            if (winner == null) {
                throw conflict;
            }
            return checkOwner(winner, userId, strategyId);
        }
    }

    private LotteryRecord checkOwner(LotteryRecord record, String userId, Long strategyId) {
        if (!record.getUserId().equals(userId) || !record.getStrategyId().equals(strategyId)) {
            throw new RequestConflictException();
        }
        return record;
    }

    public static class RequestConflictException extends RuntimeException {
        public RequestConflictException() {
            super("请求号已被其他用户或策略使用");
        }
    }
}
