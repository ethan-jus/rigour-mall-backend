package com.rigour.mall.finance.internal;

import com.rigour.mall.finance.api.PaymentTransactions;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface PaymentTransactionMapper extends PaymentTransactions {
    @Override
    List<Txn> all(@Param("orderNo") String orderNo);

    @Override
    Txn find(@Param("txnNo") String txnNo);

    @Override
    Txn lock(@Param("orderNo") String orderNo, @Param("txnNo") String txnNo);

    @Override
    Txn findOccupant(@Param("channel") String channel, @Param("channelTxnNo") String channelTxnNo);

    @Override
    int insert(@Param("txn") NewTxn txn);

    @Override
    int claim(@Param("id") long id, @Param("orderNo") String orderNo, @Param("txnNo") String txnNo,
              @Param("channelTxnNo") String channelTxnNo, @Param("paidAt") LocalDateTime paidAt);

    @Override
    int close(@Param("orderNo") String orderNo, @Param("txnNo") String txnNo);

    @Override
    int fail(@Param("orderNo") String orderNo, @Param("txnNo") String txnNo);

    @Override
    int markReconcile(@Param("orderNo") String orderNo, @Param("txnNo") String txnNo);

    @Override
    int reconcileSucceeded(@Param("orderNo") String orderNo, @Param("txnNo") String txnNo);
}
