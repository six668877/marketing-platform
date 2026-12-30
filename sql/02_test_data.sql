-- 仅用于首次初始化。遇到主键冲突应停止执行并回滚，不覆盖已消耗的库存。
SET NAMES utf8mb4;
START TRANSACTION;

INSERT INTO lottery_strategy (id, name, description, enabled, fallback_prize_id)
VALUES (1002, '日常福利抽奖', '用于验证单次抽奖、次数解锁和库存扣减', 1, 1);

INSERT INTO lottery_prize
    (id, strategy_id, name, type, reward_min, reward_max, weight,
     total_stock, remaining_stock, unlock_count, sort_order)
VALUES
    (1, 1002, '随机积分',        'POINTS',          1,  5, 5000,  NULL,  NULL,  0, 1),
    (2, 1002, '10 次 AI 对话',   'CHAT_CREDITS',   10, 10, 3000, 10000, 10000,  0, 2),
    (3, 1002, '1 天会员体验卡',  'MEMBERSHIP_DAYS', 1,  1, 1500,  1000,  1000,  0, 3),
    (4, 1002, '7 天会员体验卡',  'MEMBERSHIP_DAYS', 7,  7,  400,   100,   100,  5, 4),
    (5, 1002, '30 天会员体验卡', 'MEMBERSHIP_DAYS', 30, 30,  100,    10,    10, 10, 5);

COMMIT;
