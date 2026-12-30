package com.lxy.marketing.mapper;

import com.lxy.marketing.entity.LotteryRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Transactional
class LotteryRecordMapperTest {
    @Autowired
    private LotteryRecordMapper records;

    private final String userId = UUID.randomUUID().toString();

    private LotteryRecord record(String user) {
        LotteryRecord record = new LotteryRecord();
        record.setRequestId(UUID.randomUUID().toString());
        record.setUserId(user);
        record.setStrategyId(1002L);
        record.setCandidatePrizeId(4L);
        record.setFinalPrizeId(1L);
        record.setRewardAmount(3);
        record.setResultReason("NOT_UNLOCKED");
        return record;
    }

    @Test
    void readsOriginalResultByRequestId() {
        LotteryRecord record = record(userId);
        assertThat(records.selectByRequestId(record.getRequestId())).isNull();
        assertThat(records.insert(record)).isOne();
        assertThat(record.getId()).isPositive();
        LotteryRecord saved = records.selectByRequestId(record.getRequestId());
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved).usingRecursiveComparison().ignoringFields("createdAt").isEqualTo(record);
    }

    @Test
    void requestIdMustBeUniqueEvenAcrossUsers() {
        LotteryRecord first = record(userId);
        records.insert(first);
        LotteryRecord retry = record(userId + "-other");
        retry.setRequestId(first.getRequestId());
        assertThatThrownBy(() -> records.insert(retry)).isInstanceOf(DuplicateKeyException.class);
        assertThat(records.selectByRequestId(first.getRequestId()).getUserId()).isEqualTo(userId);
    }

    @Test
    void countsCompletedDrawsIncludingFallbackOnlyForThisUserAndStrategy() {
        assertThat(records.countByUserIdAndStrategyId(userId, 1002L)).isZero();
        LotteryRecord normal = record(userId);
        normal.setCandidatePrizeId(1L);
        normal.setResultReason("NORMAL");
        records.insert(normal);
        LotteryRecord blacklist = record(userId);
        blacklist.setCandidatePrizeId(null);
        blacklist.setResultReason("BLACKLIST");
        records.insert(blacklist);
        records.insert(record(userId + "-other"));

        assertThat(records.selectByRequestId(blacklist.getRequestId()).getCandidatePrizeId()).isNull();
        assertThat(records.countByUserIdAndStrategyId(userId, 1002L)).isEqualTo(2L);
        assertThat(records.countByUserIdAndStrategyId(userId, 1003L)).isZero();
    }
}
