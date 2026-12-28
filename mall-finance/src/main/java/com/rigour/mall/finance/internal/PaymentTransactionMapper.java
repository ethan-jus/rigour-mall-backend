package com.rigour.mall.finance.internal;

import com.rigour.mall.finance.api.PaymentTransactions;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 支付流水 SQL 映射；不直接暴露为 PaymentTransactions，由 DatabasePaymentTransactions 校验后调用。 */
@Mapper
interface PaymentTransactionMapper {
    List<PaymentTransactions.Txn> all(@Param("orderNo") String orderNo);

    PaymentTransactions.Txn find(@Param("txnNo") String txnNo);

    PaymentTransactions.Txn lock(@Param("orderNo") String orderNo, @Param("txnNo") String txnNo);

    PaymentTransactions.Txn findOccupant(@Param("channel") String channel,
                                         @Param("channelTxnNo") String channelTxnNo);

    LocalDateTime repaymentExpiry(@Param("txnNo") String txnNo);

    List<PaymentTransactions.Txn> expiredRepayments(@Param("afterId") long afterId, @Param("limit") int limit);

    int insert(@Param("txn") PaymentTransactions.NewTxn txn);

    int claim(@Param("id") long id, @Param("orderNo") String orderNo, @Param("txnNo") String txnNo,
              @Param("channelTxnNo") String channelTxnNo, @Param("paidAt") LocalDateTime paidAt);

    int close(@Param("orderNo") String orderNo, @Param("txnNo") String txnNo);

    int fail(@Param("orderNo") String orderNo, @Param("txnNo") String txnNo);

    int markReconcile(@Param("orderNo") String orderNo, @Param("txnNo") String txnNo);

    int reconcileSucceeded(@Param("orderNo") String orderNo, @Param("txnNo") String txnNo);
}
