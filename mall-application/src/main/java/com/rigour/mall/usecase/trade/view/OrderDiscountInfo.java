package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 只读订单详情的折扣能力提示。
 *
 * @param eligible 当前订单是否可以设置销售折扣。
 * @param canRestore 本次是否可以还原折扣。
 * @param reason 相关操作未接入时的原因。
 * @param originalPayableAmount 可以恢复时最初锁定的应付金额，人民币元。
 * @param options 可选择的销售折扣和应付预览。
 * @param currentRateBps 当前成交倍率基点，历史未记载时为空。
 * @param savedRuleCode 当前销售折扣对应的规则编码快照。
 * @param savedRuleName 当前销售折扣对应的规则名称快照。
 * @param savedBy 当前销售折扣的确认员工姓名。
 * @param savedAt 当前销售折扣生效时间，UTC。
 * @param history 按计价版本倒序排列的最近五次调价或恢复记录。
 */
public record OrderDiscountInfo(
        @Schema(description = "当前订单是否可以设置销售折扣。") boolean eligible,
        @Schema(description = "本次是否可以还原折扣。") boolean canRestore,
        @Schema(description = "相关操作未接入时的原因。") String reason,
        @Schema(description = "可选择的销售折扣和应付预览。") List<OrderDiscountOption> options,
        @Schema(description = "可以恢复时最初锁定的应付金额，人民币元。") BigDecimal originalPayableAmount,
        @Schema(description = "当前成交倍率基点，历史未记载时为空。") Integer currentRateBps,
        @Schema(description = "当前销售折扣对应的规则编码快照。") String savedRuleCode,
        @Schema(description = "当前销售折扣对应的规则名称快照。") String savedRuleName,
        @Schema(description = "当前销售折扣的确认员工姓名。") String savedBy,
        @Schema(description = "当前销售折扣生效时间，UTC。") Instant savedAt,
        @Schema(description = "按计价版本倒序排列的最近五次调价或恢复记录。") List<OrderDiscountChange> history) {
    /** 列表和写入操作只判定权限与价格，详情另行装配历史。 */
    public OrderDiscountInfo(boolean eligible, boolean canRestore, String reason, List<OrderDiscountOption> options) {
        this(eligible, canRestore, reason, options, null, null, null, null, null, null, List.of());
    }
}
