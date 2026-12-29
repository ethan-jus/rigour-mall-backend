package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** 本人账期单的历史站内提醒，不表示用户已读。 */
public record MiniCreditNotice(
        @Schema(description = "本人账期订单号。") String orderNo,
        @Schema(description = "原采购俱乐部编码。") String clubCode,
        @Schema(description = "发送时的提醒节点，例如 BEFORE_3D、DUE_DAY、OVERDUE_1D。") String remindNode,
        @Schema(description = "提醒时记录的到期日，北京时间。") LocalDate dueDate,
        @Schema(description = "提醒发出时的未付金额，元。当前应付以最新应收为准。") BigDecimal unpaidAmount,
        @Schema(description = "小程序站内提醒实际发送时间，UTC。") Instant sentAt) {}
