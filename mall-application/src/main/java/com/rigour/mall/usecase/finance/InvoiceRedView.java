package com.rigour.mall.usecase.finance;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;

/** 商户销项红字发票及重开状态。净额仅用于展示，提交时重新锁定核对。 */
public record InvoiceRedView(
        @Schema(description = "原申请号") String requestNo,
        @Schema(description = "关联订单号") String orderNo,
        @Schema(description = "原发票票面号码") String printedNo,
        @Schema(description = "红票业务编号") String redNo,
        @Schema(description = "红字发票号码") String receiptNo,
        @Schema(description = "红字发票开票日期") LocalDate issuedOn,
        @Schema(description = "本次红冲金额，元") BigDecimal amount,
        @Schema(description = "原票金额，元") BigDecimal totalAmount,
        @Schema(description = "原票当前累计红冲金额，元") BigDecimal credited,
        @Schema(description = "按登记顺序截至本笔的累计红冲金额，元") BigDecimal creditedThroughReceipt,
        @Schema(description = "本次红冲原因") String reason,
        @Schema(description = "是否留有红票原件") boolean hasFile,
        @Schema(description = "重开申请号，未生成时为空") String reopenedRequestNo,
        @Schema(description = "重开申请状态") String reopenedStatus,
        @Schema(description = "关联重开申请的当前版本，未关联时为空。恢复时作为 restoreVersion 提交", nullable = true)
        Long reopenedVersion,
        @Schema(description = "是否为原申请的最后一笔红冲") boolean latest,
        @Schema(description = "当前可重开金额，元。不具备重开条件时为空") BigDecimal reopenAmount,
        @Schema(description = "已核实全额退款或全额冲减，无需重开") boolean noReissueNeeded) {}
