package com.rigour.mall.usecase.trade;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 订单放行、推送返回后仍可能回滚。仅以外层事务完成通知记录最终结果，不记录付款或签约凭证。 */
final class DeliveryTransactionLog {
    private static final Logger LOG = LoggerFactory.getLogger(DeliveryTransactionLog.class);

    private DeliveryTransactionLog() {}

    static void observe(String operation, String orderNo, String key, long start) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                String result = switch (status) {
                    case STATUS_COMMITTED -> "提交";
                    case STATUS_ROLLED_BACK -> "回滚";
                    default -> "未知，请核对";
                };
                LOG.atLevel(status == STATUS_COMMITTED ? Level.INFO : Level.WARN)
                        .log("{} 事务结束，订单号={} 请求键={} 结果={} 总耗时毫秒={}",
                                operation, orderNo, key, result, (System.nanoTime() - start) / 1_000_000);
            }
        });
    }
}
