package com.rigour.mall.finance.internal;

import com.rigour.mall.finance.api.OrderReturns;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 财务域只按授权的订单号和售后号访问退款数据。 */
@Mapper
interface OrderReturnsMapper extends OrderReturns {
    @Override
    List<Dispatch> pendingRefunds(@Param("after") long after);

    @Override
    boolean postingExists(@Param("orderNo") String orderNo, @Param("no") String afterSaleNo);

    @Override
    List<String> reviewPostings(@Param("orderNo") String orderNo, @Param("nos") List<String> afterSaleNos);

    @Override
    int enqueue(@Param("id") long id, @Param("orderNo") String orderNo, @Param("no") String afterSaleNo);

    @Override
    List<Posting> duePostings();

    @Override
    int resolve(@Param("task") Posting task, @Param("status") String status);

    @Override
    int posted(@Param("orderNo") String orderNo, @Param("no") String afterSaleNo);

    @Override
    List<Entry> entries(@Param("orderNo") String orderNo);

    @Override
    List<Part> parts(@Param("orderNo") String orderNo);

    @Override
    List<Payment> payments(@Param("orderNo") String orderNo);

    @Override
    String findOrderNoByRefund(@Param("refundNo") String refundNo);

    @Override
    boolean unresolved(@Param("orderNo") String orderNo);

    @Override
    int addPart(@Param("part") Part part);

    @Override
    int addEntry(@Param("entry") Entry entry);

    @Override
    int reserve(@Param("id") long id, @Param("entry") Entry entry);

    @Override
    int reduce(@Param("entry") Entry entry, @Param("version") long version);

    @Override
    int startAttempt(@Param("id") long id, @Param("refundNo") String refundNo, @Param("attemptNo") int attemptNo);

    @Override
    ReceiptWindow receiptWindow(@Param("refundNo") String refundNo, @Param("attemptNo") int attemptNo);

    @Override
    int recordAttempt(@Param("entry") Entry entry, @Param("attemptNo") int attemptNo, @Param("status") String status,
                      @Param("failureCode") String failureCode, @Param("time") LocalDateTime time);

    @Override
    int changeStatus(@Param("entry") Entry entry, @Param("status") String status);

    @Override
    int complete(@Param("entry") Entry entry, @Param("channelNo") String channelNo, @Param("refundedAt") LocalDateTime refundedAt);

}
