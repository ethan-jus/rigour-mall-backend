package com.rigour.mall.usecase.finance.ledger;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/**
 * 批量确认收款中的一笔核销。
 *
 * @param receivableNo 订单应收单号。
 * @param version 当前账款版本，必须为正整数。
 * @param transactionNo 实际渠道或银行流水号，最长 128 位。
 * @param amount 确认金额，以元计，正数且最多两位小数。
 * @param fileKeys 当前凭证图片对象键，至多十个。
 */
public record ReceivableItem(
        @Schema(description = "订单应收单号。") String receivableNo,
        @Schema(description = "当前账款版本，必须为正整数。") long version,
        @Schema(description = "实际渠道或银行流水号，最长 128 位。") String transactionNo,
        @Schema(description = "确认金额，以元计，正数且最多两位小数。") BigDecimal amount,
        @Schema(description = "当前凭证图片对象键，至多十个。") List<String> fileKeys) {
    LedgerConfirmation confirmation() {
        return new LedgerConfirmation(version, transactionNo, amount, fileKeys);
    }
}
