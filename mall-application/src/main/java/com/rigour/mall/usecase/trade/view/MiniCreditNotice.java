package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** 本人账期单的历史站内提醒，不表示用户已读。 */
public record MiniCreditNotice(
        @Schema(description = "本人账期订单号。") String orderNo,
        @Schema(description = "原采购俱乐部编码。") String clubCode,
        @Schema(description = "BEFORE_ND 为配置提前 N 天的窗口提醒，DUE_DAY 为到期日，OVERDUE_ND 为实际逾期第 N 天。未结清时距上次逾期提醒满 7 天再提醒。") String remindNode,
        @Schema(description = "提醒时记录的到期日，北京时间。") LocalDate dueDate,
        @Schema(description = "提醒发出时的未付金额，元。当前应付以最新应收为准。") BigDecimal unpaidAmount,
        @Schema(description = "小程序站内提醒实际发送时间，UTC。") Instant sentAt) {}
