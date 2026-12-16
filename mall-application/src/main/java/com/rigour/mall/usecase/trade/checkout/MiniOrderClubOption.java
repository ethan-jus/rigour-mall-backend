package com.rigour.mall.usecase.trade.checkout;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 已核验会员可选择的采购俱乐部。
 *
 * @param clubId 采购俱乐部编号的十进制字符串。
 * @param clubCode 俱乐部业务编码。
 * @param clubName 俱乐部展示名称。
 * @param purchaseRole 当前有效采购角色。
 * @param creditAllowed 该角色可发起账期报价，实际档位额度另核。
 */
public record MiniOrderClubOption(
        @Schema(description = "俱乐部主键，以十进制字符串传输。") String clubId,
        @Schema(description = "俱乐部业务编码。") String clubCode,
        @Schema(description = "俱乐部名称。") String clubName,
        @Schema(description = "OWNER 负责人或 MANAGER 店长。") String purchaseRole,
        @Schema(description = "此采购角色可发起账期报价，实际档位和额度由报价复核。") boolean creditAllowed) {}
