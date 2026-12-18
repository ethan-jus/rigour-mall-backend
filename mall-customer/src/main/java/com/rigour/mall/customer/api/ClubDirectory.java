package com.rigour.mall.customer.api;

import com.rigour.mall.foundation.PageResponse;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 03 俱乐部列表（俱乐部档案、采购角色、附件与等级规则）公开契约，归属 mall-customer 模块。
 */
public interface ClubDirectory {
    enum ClubStatus {
        ENABLED,
        DISABLED
    }

    record ClubManagerItem(
            long id,
            String roleType,
            String memberName,
            String memberPhone,
            String status) {}

    record ClubAttachmentItem(
            long id,
            String category,
            String fileName,
            String fileKey) {}

    record ClubOrderItem(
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

    record ClubAfterSaleItem(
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
     * 俱乐部档案的开票申请摘要。
     *
     * @param requestNo 开票申请单号。
     * @param title 申请时的发票抬头。
     * @param totalAmount 申请金额，人民币元。
     * @param invoiceType VAT_NORMAL 增值税普通发票、VAT_SPECIAL 增值税专用发票。
     * @param status NOT_APPLIED 未申请（既无有效申请也无有效蓝票）、PENDING 待开票、ISSUED 已开票。
     * @param createdAt 申请时间，UTC。
     * @param orderNos 当前俱乐部名下关联该申请的有效订单号，多个以逗号分隔。
     */
    record ClubInvoiceItem(
            String requestNo,
            String title,
            BigDecimal totalAmount,
            String invoiceType,
            String status,
            LocalDateTime createdAt,
            String orderNos) {}

    record ClubLevelRuleItem(
            long id,
            String ruleVersion,
            String levelCode,
            String levelName,
            BigDecimal minCompletedAmount,
            BigDecimal discountRate,
            String status,
            long version) {}

    record ClubItem(
            long id,
            String clubCode,
            String coordCode,
            String name,
            ClubStatus status,
            String levelCode,
            BigDecimal totalCompletedAmount,
            String provinceCode,
            String provinceName,
            String cityCode,
            String cityName,
            String districtCode,
            String districtName,
            String detailAddress,
            String ownerName,
            String ownerPhone,
            String invoiceTitle,
            String taxNo,
            String remark,
            long goodsCount,
            BigDecimal paidAmount,
            long paidOrderCount,
            long accountOrderCount,
            long contractCount,
            BigDecimal accountUnpaidAmount,
            long afterSaleCount,
            long invoiceCount,
            long version,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {}

    record ClubDetail(
            ClubItem club,
            List<ClubManagerItem> managers,
            List<ClubAttachmentItem> attachments,
            List<ClubOrderItem> paidOrders,
            List<ClubOrderItem> accountOrders,
            List<ClubAfterSaleItem> afterSales,
            List<ClubInvoiceItem> invoices) {}

    record ClubSummary(long totalClubs, long orderedClubs, long unorderedClubs) {}

    record ClubOption(long id, String clubCode, String name, String levelCode) {}

    record ClubFilter(
            String keyword,
            String levelCode,
            Boolean ordered,
            String cityCode,
            ClubStatus status,
            int page,
            int size) {}

    record ManagerInput(String memberName, String memberPhone) {}

    record AttachmentInput(String category, String fileName, String fileKey) {}

    record ClubSaveCommand(
            String clubCode,
            String coordCode,
            String name,
            ClubStatus status,
            String levelCode,
            String provinceCode,
            String cityCode,
            String districtCode,
            String detailAddress,
            String ownerName,
            String ownerPhone,
            String invoiceTitle,
            String taxNo,
            String remark,
            List<ManagerInput> managers,
            List<AttachmentInput> attachments) {}

    record LevelRuleInput(
            String levelCode,
            String levelName,
            BigDecimal minCompletedAmount,
            BigDecimal discountRate) {}

    PageResponse<ClubItem> list(ClubFilter filter);

    ClubSummary summary();

    List<ClubOption> options();

    default ClubDetail get(long id) { return get(id, 1); }

    ClubDetail get(long id, int page);

    ClubItem profile(long id);

    String regionPrefix(String province, String city, String district);

    /** 供导入按唯一编码跳过存量档案，包含已经移除的档案。 */
    List<String> existingCodes(List<String> codes);

    ClubDetail create(ClubSaveCommand command, long operatorId);

    ClubDetail update(long id, long expectedVersion, ClubSaveCommand command, long operatorId);

    ClubItem updateStatus(long id, long expectedVersion, ClubStatus status, long operatorId);

    void delete(long id, long expectedVersion, long operatorId);

    List<ClubLevelRuleItem> levelRules();

    List<ClubLevelRuleItem> saveLevelRules(List<LevelRuleInput> rules, long operatorId);
}
