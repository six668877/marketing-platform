-- 在 MySQL 8.0 的 marketing_platform 库中执行，本地验证版本为 8.0.46。
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS lottery_strategy (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    name              VARCHAR(100) NOT NULL,
    description       VARCHAR(255) NULL,
    enabled           TINYINT      NOT NULL DEFAULT 0,
    fallback_prize_id BIGINT       NOT NULL COMMENT '策略启用前校验兜底奖品归属、库存和门槛',
    created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT chk_strategy_enabled CHECK (enabled IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='抽奖策略';

CREATE TABLE IF NOT EXISTS lottery_prize (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    strategy_id     BIGINT       NOT NULL,
    name            VARCHAR(100) NOT NULL,
    type            VARCHAR(32)  NOT NULL COMMENT '奖励类型决定数量单位',
    reward_min      INT          NOT NULL,
    reward_max      INT          NOT NULL,
    weight          INT          NOT NULL COMMENT '按本次候选奖品的总权重计算概率',
    total_stock     INT          NULL COMMENT '与剩余库存同时为 NULL 表示不限量',
    remaining_stock INT          NULL COMMENT '0 表示已发完',
    unlock_count    INT          NOT NULL DEFAULT 0 COMMENT '抽奖前须已完成的次数',
    sort_order      INT          NOT NULL DEFAULT 0,
    enabled         TINYINT      NOT NULL DEFAULT 1,
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_prize_strategy_id (strategy_id, id),
    CONSTRAINT fk_prize_strategy FOREIGN KEY (strategy_id) REFERENCES lottery_strategy (id),
    CONSTRAINT chk_prize_enabled CHECK (enabled IN (0, 1)),
    CONSTRAINT chk_prize_reward CHECK (reward_min > 0 AND reward_max >= reward_min),
    CONSTRAINT chk_prize_weight CHECK (weight > 0),
    CONSTRAINT chk_prize_unlock CHECK (unlock_count >= 0),
    CONSTRAINT chk_prize_stock CHECK (
        (total_stock IS NULL AND remaining_stock IS NULL)
        OR (total_stock IS NOT NULL AND remaining_stock IS NOT NULL
            AND remaining_stock BETWEEN 0 AND total_stock)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='各策略的奖品、权重和库存';

CREATE TABLE IF NOT EXISTS lottery_record (
    id                 BIGINT      NOT NULL AUTO_INCREMENT,
    request_id         VARCHAR(64) COLLATE utf8mb4_0900_bin NOT NULL COMMENT '同一次抽奖重试时保持不变',
    user_id            VARCHAR(64) COLLATE utf8mb4_0900_bin NOT NULL,
    strategy_id        BIGINT      NOT NULL,
    candidate_prize_id BIGINT      NULL COMMENT '未进入随机抽取时为空',
    final_prize_id     BIGINT      NOT NULL,
    reward_amount      INT         NOT NULL COMMENT '本次实际获得的数量',
    result_reason      VARCHAR(32) NOT NULL COMMENT '正常中奖或触发兜底的原因',
    created_at         DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_record_request (request_id),
    KEY idx_record_user_strategy_time (user_id, strategy_id, created_at),
    CONSTRAINT chk_record_reward CHECK (reward_amount > 0),
    -- 同时校验策略和奖品，防止把其他奖池的奖品写入本次记录。
    CONSTRAINT fk_record_candidate FOREIGN KEY (strategy_id, candidate_prize_id)
        REFERENCES lottery_prize (strategy_id, id),
    CONSTRAINT fk_record_final FOREIGN KEY (strategy_id, final_prize_id)
        REFERENCES lottery_prize (strategy_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='已完成的抽奖记录';
