package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerPosting;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 支付方验签、保存成功流水并放行交易后调用。这里只核销已有应收，不代写支付结果或放行订单。 */
@Service
public class CashPaymentSettlement {
    private static final Logger LOG = LoggerFactory.getLogger(CashPaymentSettlement.class);
    private final TradeOrderAdministration writes;
    private final TradeOrderReads orders;
    private final FinanceLedgers finance;

    CashPaymentSettlement(TradeOrderAdministration writes, TradeOrderReads orders, FinanceLedgers finance) {
        this.writes = writes;
        this.orders = orders;
        this.finance = finance;
    }

    /** 与人工收款和开票保持相同锁顺序。首次核销返回 true，同一渠道交易重试返回 false。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean settle(String orderNo, String channelTransactionNo) {
        if (orderNo == null || orderNo.isBlank() || channelTransactionNo == null || channelTransactionNo.isBlank()) {
            throw BizException.badRequest("现金核销需要销售订单号和渠道流水号");
        }
        LOG.info("核对现金订单到账，订单号={}", orderNo);
        if (writes.lockOrder(orderNo) == null) throw BizException.notFound("销售订单无效");
        var order = orders.find(orderNo);
        var balance = LedgerPolicy.existing(finance.receivableByOrder(orderNo, true));
        var payments = finance.collectionTransactions(List.of(orderNo), true);
        if (!LedgerPolicy.cashMatched(balance, order, payments)
                || !channelTransactionNo.equals(payments.getFirst().transactionNo())) {
            if (order != null) {
                var txn = payments.size() == 1 ? payments.getFirst() : null;
                LOG.warn("现金核销未匹配，订单号={}，履约={}，报价版本={}，流水版本={}，有效流水笔数={}，净应收={}，到账={}，"
                                + "下单={}，放行={}，到账时间={}，支付截止={}，核验时间={}", orderNo, order.displayStatus(),
                        order.pricingVersion(), txn == null ? null : txn.pricingVersion(), payments.size(), balance.amount(),
                        txn == null ? null : txn.amount(), order.createdAt(), order.paidAt(),
                        txn == null ? null : txn.paidAt(), order.payExpireAt(), txn == null ? null : txn.checkedAt());
            }
            throw BizException.stateConflict("现金单放行、到账流水、报价或净应收不匹配，请核对支付记录");
        }
        if (balance.status() == LedgerStatus.PAID && finance.confirmed(balance.accountNo())
                && finance.receipts(balance.accountNo()).stream().anyMatch(receipt ->
                        channelTransactionNo.equals(receipt.transactionNo()) && receipt.amount().compareTo(balance.amount()) == 0)) {
            LOG.info("现金订单已全额核销，忽略重复到账通知，订单号={}，应收单号={}", orderNo, balance.accountNo());
            return false;
        }
        if (balance.status() != LedgerStatus.OPEN || balance.paidAmount().signum() != 0) {
            throw BizException.stateConflict("现金应收单已有收款或已关闭，无法自动核销");
        }
        var txn = payments.getFirst();
        finance.receive(List.of(new LedgerPosting(balance, null, txn.transactionNo(), txn.channel(), false,
                txn.amount(), txn.paidAt(), List.of())));
        LOG.info("现金订单全额核销，订单号={}，应收单号={}，金额={}", orderNo, balance.accountNo(), txn.amount());
        return true;
    }
}
