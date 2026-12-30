package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.trade.api.OrderSettlementMode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** 确认订单页预结算。金额均为人民币元，保留两位小数。 */
public record OrderQuote(
        @Schema(description = "短期签名报价凭据，仅能成功下单一次。")
        String quoteToken,
        @Schema(description = "凭据截止时间（UTC），过期须重新预结算。")
        Instant expiresAt,
        @Schema(description = "实购商品和折扣分摊。")
        List<QuotedItem> items,
        @Schema(description = "商品折前总价（元）。")
        BigDecimal goodsAmount,
        @Schema(description = "现金最优单项优惠（元）。")
        BigDecimal discountAmount,
        @Schema(description = "运费（元）。")
        BigDecimal freightAmount,
        @Schema(description = "商品原价减优惠加运费（元）。")
        BigDecimal payableAmount,
        @Schema(description = "账期档位编码，现金为空。")
        String termCode,
        @Schema(description = "账期档位名称，现金为空。")
        String termName,
        @Schema(description = "账期自然天数，现金为空。")
        Integer creditTermDays,
        @Schema(description = "仅账期 CREDIT 为 true，现金 CASH 直接提交，无需负责人验证码。")
        boolean approvalRequired,
        @Schema(description = "可选赠品与门槛差额。")
        List<PromotionChoice> promotionOptions,
        @Schema(description = "成功可提交时为空，阻断性错误以 HTTP 错误返回。")
        List<String> blockingReasons,
        @Schema(description = "本次报价最终采用的俱乐部ID，以字符串传输；个人采购为空。")
        String clubId,
        @Schema(description = "账期订单预览，现金为空。阅读预览不签约、不建单、不产生应收。")
        CreditContractPreview contractPreview,
        @Schema(description = "本次报价的支付方式，现金或账期。")
        OrderSettlementMode settlementMode,
        @Schema(description = "本次报价使用的折扣系数，1 表示无折扣。不要从舍入后的应付金额倒推。")
        BigDecimal discountRate) {}
