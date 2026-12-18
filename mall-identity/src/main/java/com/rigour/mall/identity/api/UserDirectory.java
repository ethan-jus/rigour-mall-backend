package com.rigour.mall.identity.api;

import com.rigour.mall.foundation.PageResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 02 用户列表（商城自然人用户主档）公开契约，归属 mall-identity 模块。
 */
public interface UserDirectory {
    enum UserStatus {
        ACTIVE,
        FROZEN
    }

    record UserItem(
            long id,
            String userNo,
            String displayName,
            String verifiedPhone,
            UserStatus status,
            Long primaryClubId,
            Long clubId,
            String clubName,
            String sourceChannel,
            String remark,
            long browseCount,
            long orderGoodsCount,
            BigDecimal paidAmount,
            long paidOrderCount,
            long accountOrderCount,
            long contractCount,
            BigDecimal accountUnpaidAmount,
            long afterSaleCount,
            long invoiceCount,
            LocalDateTime lastLoginAt,
            long version,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {}

    record UserSummary(
            long totalUsers,
            long activeLast30Days,
            BigDecimal accountUnpaidAmount,
            long pendingAfterSales) {}

    record UserBrowseLogItem(
            long id,
            String sourcePage,
            String productName,
            LocalDateTime browsedAt,
            Integer durationSeconds) {}

    record UserOrderItem(
            String orderNo,
            String goodsSummary,
            BigDecimal payableAmount,
            String payMode,
            String status,
            LocalDateTime completedAt,
            LocalDateTime createdAt,
            boolean paid,
            LocalDateTime lastAcceptedAt,
            Boolean fullyAccepted,
            boolean hasContract) {}

    record UserAfterSaleItem(
            String aftersaleNo,
            String orderNo,
            String aftersaleType,
            String status,
            String reasonDetail,
            BigDecimal refundAmount,
            LocalDateTime createdAt,
            String goodsSummary,
            String returnTrackingNo) {}

    /**
     * 用户档案的开票申请摘要。
     *
     * @param requestNo 开票申请单号。
     * @param title 申请时的发票抬头。
     * @param totalAmount 申请金额，人民币元。
     * @param invoiceType VAT_NORMAL 增值税普通发票、VAT_SPECIAL 增值税专用发票。
     * @param status NOT_APPLIED 未申请（既无有效申请也无有效蓝票）、PENDING 待开票、ISSUED 已开票。
     * @param createdAt 申请时间，UTC。
     * @param orderNos 当前用户名下关联该申请的有效订单号，多个以逗号分隔。
     */
    record UserInvoiceItem(
            String requestNo,
            String title,
            BigDecimal totalAmount,
            String invoiceType,
            String status,
            LocalDateTime createdAt,
            String orderNos) {}

    record UserDetail(
            UserItem user,
            List<UserBrowseLogItem> browseLogs,
            List<UserOrderItem> paidOrders,
            List<UserOrderItem> accountOrders,
            List<UserAfterSaleItem> afterSales,
            List<UserInvoiceItem> invoices) {}

    record UserFilter(
            String keyword,
            Long clubId,
            UserStatus status,
            LocalDate regStart,
            LocalDate regEnd,
            int page,
            int size) {}

    record UserUpdateCommand(
            String displayName,
            String verifiedPhone,
            Long primaryClubId,
            UserStatus status,
            String remark) {}

    PageResponse<UserItem> list(UserFilter filter);

    List<UserItem> exportAll(UserFilter filter);

    UserSummary summary();

    default UserDetail get(long id) { return get(id, 1); }

    UserDetail get(long id, int page);

    UserDetail update(long id, long expectedVersion, UserUpdateCommand command, long operatorId);

    /** 从 02 用户档案移除，保留登录身份及历史单据。返回删除前的档案供同一事务记审计。 */
    UserItem delete(long id, long expectedVersion, long operatorId);

    UserItem updateStatus(long id, long expectedVersion, UserStatus status, long operatorId);
}
