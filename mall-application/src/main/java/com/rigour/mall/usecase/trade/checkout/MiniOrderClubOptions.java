package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.trade.api.OrderSettlementMode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 小程序提交订单前的采购主体选项。
 *
 * @param items 此会员当前可采购的俱乐部。
 * @param defaultClubId 仅一个可采购俱乐部时的默认 ID，其他场景为空。
 * @param choiceRequired 是否必须先明确选择俱乐部。
 * @param allowedSettlementModes 当前采购角色可发起报价的结算方式。
 */
public record MiniOrderClubOptions(
        @Schema(description = "当前有效的采购俱乐部。") List<MiniOrderClubOption> items,
        @Schema(description = "仅有一个俱乐部时为默认俱乐部ID，以字符串传输。") String defaultClubId,
        @Schema(description = "多个俱乐部时必须选择采购主体。") boolean choiceRequired,
        @Schema(description = "个人采购仅 CASH；俱乐部可发起 CASH 或 CREDIT 报价。")
        List<OrderSettlementMode> allowedSettlementModes) {}
