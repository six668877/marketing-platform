package com.lxy.marketing.service;

import com.lxy.marketing.mapper.LotteryPrizeMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class StockRuleNode implements RuleTreeNode {
    private final LotteryPrizeMapper prizes;

    public StockRuleNode(LotteryPrizeMapper prizes) {
        this.prizes = prizes;
    }

    @Override
    public Key key() {
        return Key.STOCK;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Outcome apply(RuleTreeContext context) {
        // 手动构造时也不能脱离事务写入。MANDATORY 本身不会拒绝已有的只读事务。
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalTransactionStateException("库存节点需要已有的可写事务");
        }
        context.checkStockAllowed();
        if (context.candidate.getRemainingStock() == null) {
            return Outcome.UNLIMITED;
        }
        Long prizeId = context.candidate.getId();
        int rows = prizes.deductStock(context.strategyId, prizeId);
        if (rows == 1) {
            context.markStockDeducted();
            return Outcome.STOCK_SUCCESS;
        }
        if (rows != 0) {
            throw new IllegalStateException("库存扣减行数异常");
        }
        // 更新失败后用锁定读区分真正售罄与禁用、归属变化等异常。
        Integer stock = prizes.selectRemainingStockForUpdate(context.strategyId, prizeId);
        if (!Integer.valueOf(0).equals(stock)) {
            throw new IllegalStateException("库存扣减失败，奖品状态异常");
        }
        return Outcome.SOLD_OUT;
    }
}
