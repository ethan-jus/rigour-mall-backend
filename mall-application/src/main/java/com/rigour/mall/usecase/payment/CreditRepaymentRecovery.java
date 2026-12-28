package com.rigour.mall.usecase.payment;

import com.rigour.mall.finance.api.PaymentTransactions;
import com.rigour.mall.integration.wechatpay.WechatPayProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 跨轮推进游标，避免持续返回未知的订单阻塞后续查单。 */
@Component
class CreditRepaymentRecovery {
    private static final Logger LOG = LoggerFactory.getLogger(CreditRepaymentRecovery.class);
    private static final int BATCH = 20;
    private final WechatPayProperties properties;
    private final PaymentTransactions payments;
    private final WechatPrepayment prepayment;
    private long cursor;

    CreditRepaymentRecovery(WechatPayProperties properties, PaymentTransactions payments, WechatPrepayment prepayment) {
        this.properties = properties;
        this.payments = payments;
        this.prepayment = prepayment;
    }

    @Scheduled(fixedDelay = 60000)
    void recover() {
        if (!properties.ready()) {
            return;
        }
        var batch = payments.expiredRepayments(cursor, BATCH);
        for (var txn : batch) {
            try {
                prepayment.recoverExpired(txn);
            } catch (RuntimeException failure) {
                LOG.error("账期还款查单失败，保留流水稍后重试，流水号={}", txn.txnNo(), failure);
            }
        }
        cursor = batch.size() < BATCH ? 0 : batch.getLast().id();
    }
}
