package com.rigour.mall.usecase.trade.checkout;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/** 采购主体本次查询可用的档位。只供选择，报价和提交时继续按实时条件核验。 */
public record MiniCreditOptions(
        @Schema(description = "选中的俱乐部主键，以十进制字符串传输。个人采购为空。") String clubId,
        @Schema(description = "俱乐部业务编号，个人采购为空。") String clubCode,
        @Schema(description = "扣除占用和冻结后的可用额度（元），首单为试算值。签约另看 signingReady。") BigDecimal availableAmount,
        @Schema(description = "本店账期上限（元）。首次使用按默认额度试算，成功签约下单后才建立额度记录。无有效配置或无权查询时为空。") BigDecimal creditLimit,
        @Schema(description = "已占用的授信金额（元），不含冻结。不可查询时为空。") BigDecimal usedAmount,
        @Schema(description = "冻结的授信金额（元），不可查询时为空。") BigDecimal frozenAmount,
        @Schema(description = "当前现金支付是否启用，独立于账期档位和首选方式。") boolean cashEnabled,
        @Schema(description = "当前主体可用的首选档位，CASH表示现金。无可用方式时为空。") String defaultTermCode,
        @Schema(description = "当前会员的本店采购角色资料、短信及签约服务是否就绪。负责人验证码只授权本单。以本次报价的 signable 为准。") boolean signingReady,
        @Schema(description = "账期签署不可用原因，不能代替现金开关或负责人审批校验。") String signBlockReason,
        @Schema(description = "有效档位列表。个人、额度不足或无生效合同时为空。") List<Term> items) {

    /** 当前可选档位及最新生效模板，不包含授信账户内部主键。 */
    public record Term(
            @Schema(description = "传给预结算和提交订单的账期档位编码。") String termCode,
            @Schema(description = "账期档位名称。") String termName,
            @Schema(description = "账期自然日数，从北京时间下单日开始计算。") int creditTermDays,
            @Schema(description = "档位绑定的生效合同模板编码。") String templateCode,
            @Schema(description = "该模板当前生效的业务版本号。") int templateVersion,
            @Schema(description = "本档当前生效模板的乙方（供货方），不代表其他档位或既有订单的签约主体。") String sellerName) {}
}
