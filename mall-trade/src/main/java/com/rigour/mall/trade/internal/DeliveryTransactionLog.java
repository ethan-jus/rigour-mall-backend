package com.rigour.mall.trade.internal;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 仓库调用方还有扣库或物流写入，方法返回不代表外层事务已经提交。只保留批次定位信息。 */
final class DeliveryTransactionLog {
    private DeliveryTransactionLog() {}

    static void observe(System.Logger log, String operation, String orderNo, String batch, long start) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                String result = switch (status) {
                    case STATUS_COMMITTED -> "提交";
                    case STATUS_ROLLED_BACK -> "回滚";
                    default -> "未知，请核对";
                };
                log.log(status == STATUS_COMMITTED ? System.Logger.Level.INFO : System.Logger.Level.WARNING,
                        "{0} 外层事务结束，订单={1} 批次={2} 结果={3} 总耗时毫秒={4}",
                        operation, orderNo, batch, result, (System.nanoTime() - start) / 1_000_000);
            }
        });
    }
}
