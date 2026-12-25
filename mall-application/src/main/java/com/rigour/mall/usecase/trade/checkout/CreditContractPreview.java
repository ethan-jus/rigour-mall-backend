package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.contract.api.ContractNumber;
import com.rigour.mall.contract.api.CheckoutContracts.SigningAuthority;
import com.rigour.mall.contract.api.CheckoutContracts.TemplateText;
import com.rigour.mall.trade.api.SalesOrderNumber;
import com.rigour.mall.usecase.dictionary.ProductUnitLabels;
import com.rigour.mall.usecase.trade.AgreementContent;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;
import java.util.Map;

/** 结算时可供阅读的生效条款。预分配业务号，不提前生成订单或合同。 */
public record CreditContractPreview(
        @Schema(description = "所选账期绑定的生效合同模板编号。") String templateCode,
        @Schema(description = "报价绑定的模板业务版本号。") int templateVersion,
        @Schema(description = "生效合同标题。") String title,
        @Schema(description = "签约信息、原文和成交明细，按纯文本完整展示。编号预分配，尚未建单。") String content,
        @Schema(description = "与原账期报价同时到期的生效模板电子章链接，未核验签约授权、无章或链接暂不可用时为空。") String sealUrl,
        @Schema(description = "本次有权查看的电子章暂时无法加载。请按原单或原报价重试。") boolean sealUnavailable,
        @Schema(description = "缺乏依据的变量名。非空禁止签署。") List<String> unresolvedVariables,
        @Schema(description = "北京时间下单日加账期自然日数，账期报价不能跨日。") LocalDate estimatedDueDate,
        @Schema(description = "仅可签时返回。本次合同及附件摘要，手签时原样回传。") String agreementDigest,
        @Schema(description = "是否允许继续签署。") boolean signable,
        @Schema(description = "无法签署的原因，可返回切换支付方式。") String signBlockReason) {

    CreditContractPreview withSealUrl(String url) {
        return new CreditContractPreview(templateCode, templateVersion, title, content, url, url == null, unresolvedVariables,
                estimatedDueDate, agreementDigest, signable, signBlockReason);
    }

    static LocalDate dueDate(LocalDateTime utc, int days) {
        return utc.atZone(ZoneOffset.UTC).withZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDate().plusDays(days);
    }

    static CreditContractPreview of(CheckoutFacts facts, TemplateText text, LocalDateTime now, long id,
            SigningAuthority authority, boolean signingReady, QuoteTickets tickets, ProductUnitLabels units) {
        var template = facts.template();
        var days = facts.credit().days();
        var due = dueDate(now, days);
        var price = facts.pricing();
        String orderNo = SalesOrderNumber.fromId(id);
        String contractNo = ContractNumber.fromOrderId(id);
        var values = new HashMap<>(Map.of(
                "合同编号", contractNo, "订单编号", orderNo, "账期天数", Integer.toString(days),
                "订单金额", "¥" + price.goods().toPlainString(), "应付金额", "¥" + price.payable().toPlainString(),
                "账期额度", "¥" + facts.credit().creditLimit().toPlainString(), "提醒天数", Integer.toString(facts.remindDays()),
                "账期到期日", due.toString()));
        // 只展开本次下单已经确定的事实。授权签署人不是收货人，不能拿收货人姓名代签。
        values.put("俱乐部名称", facts.club().clubName());
        if (authority != null) values.put("用户姓名", authority.signerName());
        var phone = facts.address().receiverPhone();
        if (phone != null && phone.matches("[0-9]{11}")) {
            values.put("联系电话", phone.substring(0, 3) + "****" + phone.substring(7));
        }
        values.put("收货地址", facts.address().detailAddress());
        values.put("商品数量", Long.toString(price.items().stream().mapToLong(row -> row.quantity()).sum()));
        values.put("商品明细", price.items().stream().map(row -> row.productName() + "（" + row.skuCode()
                + "） × " + row.quantity()).collect(Collectors.joining("；")));
        if (price.offers().stream().allMatch(o -> o.categoryName() != null && !o.categoryName().isBlank())) {
            values.put("品类", price.offers().stream().map(o -> o.categoryName()).distinct().collect(Collectors.joining("、")));
        }
        // 本流程签署在建单、收款之前。签收与签署时间不能用预览时刻代填。
        values.put("已收金额", "¥0.00");
        values.put("未付金额", "¥" + price.payable().toPlainString());
        var body = AgreementContent.expand(text.content(), values);
        String reason = authority == null ? "该采购主体或签署人授权尚未核实，请联系管理员或更换支付方式"
                : !body.missing().isEmpty() || body.text().isBlank() || text.title().isBlank()
                ? "合同信息不完整，请联系管理员或更换支付方式"
                : !signingReady ? "短信或签署服务暂不可用，请稍后重试或更换支付方式" : null;
        String content = (authority == null ? "" : parties(authority)) + "合同编号 " + contractNo + "  订单编号 " + orderNo
                + "\n" + facts.credit().termName() + "  到期日 " + due + "\n\n" + body.text() + "\n\n" + details(price, units);
        String digest = reason == null ? tickets.digest(template, text.title(), content, text.sealFileKey()) : null;
        return new CreditContractPreview(template.templateCode(), template.versionNo(), text.title(), content, null, false,
                body.missing(), due, digest, reason == null, reason);
    }

    private static String parties(SigningAuthority a) {
        return "签约信息\n甲方 " + a.buyerName() + "（" + a.buyerCode() + "）\n乙方 " + a.sellerName()
                + "（" + a.sellerCode() + "）\n甲方签署人 " + a.signerName() + "  授权编号 " + a.authorizationNo() + "\n";
    }

    private static String details(CheckoutPricing pricing, ProductUnitLabels units) {
        var out = new StringBuilder("本单成交明细\n");
        for (int i = 0; i < pricing.items().size(); i++) {
            var row = pricing.items().get(i);
            var offer = pricing.offers().get(i);
            out.append(row.productName()).append("（").append(row.skuCode()).append("）")
                    .append(row.skuSpec() == null ? "" : row.skuSpec()).append("  ¥").append(row.unitPrice())
                    .append(" × ").append(quantity(row.saleQuantity(), offer.saleUnitMode(), offer.baseUnit(), row.packQuantity(), units))
                    .append("  优惠 ¥").append(row.lineDiscountAmount()).append("  小计 ¥")
                    .append(row.linePayableAmount()).append('\n');
        }
        if (pricing.selected() != null) {
            // 已选赠品规则保留销售单位，仓配行的数量已折成基础单位。
            var gift = pricing.selected().gift();
            out.append("赠品 ").append(gift.productName()).append("（").append(gift.skuCode()).append("） × ")
                    .append(quantity(gift.quantity(), gift.unitMode(), gift.baseUnit(), gift.packQty(), units)).append('\n');
        }
        return out.append("商品 ¥").append(pricing.goods()).append("  优惠 ¥").append(pricing.discount())
                .append("  运费 ¥").append(pricing.freight()).append("  应付 ¥").append(pricing.payable()).toString();
    }

    private static String quantity(int count, SaleUnitMode mode, String baseUnit, int packQty, ProductUnitLabels units) {
        String name = CheckoutCalculator.unitName(mode, baseUnit, units);
        return count + " " + name + (mode == SaleUnitMode.CASE
                ? "（每" + name + " " + packQty + " " + units.base(baseUnit) + "）" : "");
    }
}
