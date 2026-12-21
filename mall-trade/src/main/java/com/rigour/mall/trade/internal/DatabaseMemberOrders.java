package com.rigour.mall.trade.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.trade.api.MemberOrders;
import com.rigour.mall.trade.api.OrderPaymentCandidate;
import com.rigour.mall.trade.api.OrderReadFilters;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 会员订单查询及操作记录，和交易主表同步提交。 */
@Service
class DatabaseMemberOrders implements MemberOrders {
    private final MemberOrderMapper db;
    private final IdGenerator ids;

    DatabaseMemberOrders(MemberOrderMapper db, IdGenerator ids) {
        this.db = db;
        this.ids = ids;
    }

    @Override
    public List<OrderPaymentCandidate> candidates(String userNo, List<String> managedClubs, OrderReadFilters filters,
                                                  LocalDateTime before, long beforeId, int size) {
        return db.candidates(userNo, managedClubs, filters, before, beforeId, size);
    }

    @Override
    @Transactional(readOnly = true)
    public CandidatePage page(String userNo, List<String> clubs, OrderReadFilters filters, long offset, int size) {
        if (filters.paymentStatus() != null || filters.collectionGroup() != null || offset < 0 || size <= 0) {
            throw new IllegalArgumentException("财务筛选不可先按订单分页");
        }
        long total = db.count(userNo, clubs, filters);
        return new CandidatePage(total, offset >= total ? List.of() : db.page(userNo, clubs, filters, offset, size));
    }

    @Override
    public List<PendingReminder> pendingReminders(long after, int limit) {
        return db.pendingReminders(after, limit);
    }

    @Override
    @Transactional
    public void finishReminder(long id, String receiptNo) {
        db.finishReminder(id, receiptNo);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String orderNo, long version, String userNo, long buyerId, OrderWorkflowStatus from, boolean cancel) {
        if (db.change(orderNo, version, userNo, from, cancel) != 1
                || db.logAction(ids.nextId(), orderNo, buyerId, from, cancel) != 1
                || (!cancel && db.enqueueReminder(ids.nextId(), orderNo, version) != 1)) {
            throw BizException.stateConflict("订单状态已更新，请刷新后重试");
        }
    }
}
