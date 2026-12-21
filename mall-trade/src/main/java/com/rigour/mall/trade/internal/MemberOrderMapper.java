package com.rigour.mall.trade.internal;

import com.rigour.mall.trade.api.MemberOrders;
import com.rigour.mall.trade.api.OrderPaymentCandidate;
import com.rigour.mall.trade.api.OrderReadFilters;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface MemberOrderMapper {
    List<OrderPaymentCandidate> candidates(@Param("userNo") String userNo, @Param("clubs") List<String> clubs,
                                           @Param("filters") OrderReadFilters filters, @Param("before") LocalDateTime before,
                                           @Param("beforeId") long beforeId, @Param("size") int size);
    long count(@Param("userNo") String userNo, @Param("clubs") List<String> clubs,
               @Param("filters") OrderReadFilters filters);
    List<OrderPaymentCandidate> page(@Param("userNo") String userNo, @Param("clubs") List<String> clubs,
                                     @Param("filters") OrderReadFilters filters, @Param("offset") long offset,
                                     @Param("size") int size);
    int enqueueReminder(@Param("id") long id, @Param("no") String orderNo, @Param("version") long version);
    List<MemberOrders.PendingReminder> pendingReminders(@Param("after") long after, @Param("limit") int limit);
    int finishReminder(@Param("id") long id, @Param("receiptNo") String receiptNo);

    int change(@Param("no") String orderNo, @Param("version") long version, @Param("userNo") String userNo,
               @Param("from") OrderWorkflowStatus from, @Param("cancel") boolean cancel);
    int logAction(@Param("id") long id, @Param("no") String orderNo, @Param("buyerId") long buyerId,
                  @Param("from") OrderWorkflowStatus from, @Param("cancel") boolean cancel);
}
