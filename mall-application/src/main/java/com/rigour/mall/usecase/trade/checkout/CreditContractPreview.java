package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.usecase.trade.AgreementContent;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/** 结算时仅供阅读的生效条款。跨日提交以实际下单日冻结到期日。 */
public record CreditContractPreview(
        @Schema(description = "所选账期绑定的生效合同模板编号。") String templateCode,
        @Schema(description = "报价绑定的模板业务版本号。") int templateVersion,
        @Schema(description = "生效合同标题。") String title,
        @Schema(description = "预览正文，按纯文本显示。订单和合同编号在下单后生成。") String content,
        @Schema(description = "尚无依据的变量名，不得擅自补填。") List<String> unresolvedVariables,
        @Schema(description = "若此刻下单的预计到期日。实际按北京时间下单日加账期自然日数。") LocalDate estimatedDueDate) {

    static LocalDate dueDate(LocalDateTime utc, int days) {
        return utc.atZone(ZoneOffset.UTC).withZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDate().plusDays(days);
    }

    static CreditContractPreview of(CheckoutFacts facts, CheckoutContracts.TemplateText text, LocalDateTime now) {
        var template = facts.template();
        var days = facts.credit().days();
        var due = dueDate(now, days);
        var body = AgreementContent.expand(text.content(), Map.of(
                "合同编号", "（下单后生成）", "订单编号", "（下单后生成）",
                "订单金额", "¥" + facts.pricing().goods().toPlainString(),
                "应付金额", "¥" + facts.pricing().payable().toPlainString(),
                "账期天数", Integer.toString(days), "账期到期日", due + "（预计）"));
        return new CreditContractPreview(template.templateCode(), template.versionNo(), text.title(),
                body.text(), body.missing(), due);
    }
}
