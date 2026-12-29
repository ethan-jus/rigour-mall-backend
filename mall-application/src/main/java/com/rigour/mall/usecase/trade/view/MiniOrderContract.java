package com.rigour.mall.usecase.trade.view;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** 本人订单合同预览。签署事实仅由签署状态及签后原件证明，预览不会签约或放行。 */
public record MiniOrderContract(
        @Schema(description = "本人销售订单编号。") String orderNo,
        @Schema(description = "冻结的订单合同编号。") String contractNo,
        @Schema(description = "订单采购俱乐部编号。") String clubCode,
        @Schema(description = "订单创建时引用的模板编号。") String templateCode,
        @Schema(description = "订单创建时保存的模板版本。") int versionNo,
        @Schema(description = "该版合同标题。") String title,
        @Schema(description = "按成交快照填充的预览正文，作为文本展示，不执行 HTML。") String content,
        @Schema(description = "当前缺少历史依据的变量名称，正文保留原占位符。") List<String> unresolvedVariables,
        @Schema(description = "合同状态，PENDING_SIGN 待签或 SIGNED 已签。") String status,
        @Schema(description = "成交时冻结的自然日数。") int creditDays,
        @Schema(description = "合同保存的到期日期，按北京时间下单日起算，缺失时不重算。") LocalDate dueDate,
        @Schema(description = "冻结合同金额（元）。") BigDecimal amount,
        @Schema(description = "签约时甲方名称，旧单未留存时为空。") String partyAName,
        @Schema(description = "签约时乙方名称，旧单未留存时为空。") String partyBName,
        @Schema(description = "签署人本单留存姓名，未签或缺失时为空。") String signerName,
        @Schema(description = "本单签署时的俱乐部额度上限（元），历史未留存时为空。") BigDecimal creditLimit,
        @Schema(description = "约定生效起点，取订单创建时间（UTC），不表示签署成功。") Instant effectiveAt,
        @Schema(description = "实际签署时间（UTC），未签为空。") Instant signedAt,
        @Schema(description = "本人订单在签署时留存的电子章短时链接。未签、缺档或链接暂不可用时为空，不使用当前模板章。") String sealUrl,
        @Schema(description = "本次有权查看的电子章暂时无法加载。请按原单或原报价重试。") boolean sealUnavailable,
        @Schema(description = "本人签署的原件及本次请求短期地址，未签或无文件时为空。") OrderFileReference contractFile,
        @Schema(description = "本单当前占用的额度，元。依据原预占及已释放金额，不含其他订单。缺少可靠记录时为空。") BigDecimal occupiedAmount,
        @Schema(description = "是否有本单签署人归档且摘要相符的独立手写签名。") boolean hasSignature,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Schema(description = "本人按需查看的手签私有短时链接。未请求、无留档或暂时不可读时省略。") String signatureUrl) {}
