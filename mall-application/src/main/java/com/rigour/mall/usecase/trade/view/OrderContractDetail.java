package com.rigour.mall.usecase.trade.view;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 订单授权范围内的原版合同内容及本次读取的已签文件。
 *
 * @param orderNo 订单编号。
 * @param contractNo 合同编号。
 * @param templateCode 下单时使用的合同模板编码。
 * @param versionNo 模板版本号。
 * @param title 合同标题。
 * @param content 对应版本的模板原文。
 * @param status 当前签署状态。
 * @param creditDays 成交时约定的账期天数。
 * @param dueDate 按下单日期确定的到期日。
 * @param amount 合同金额，单位为元。
 * @param signedAt 合同签署时间。
 * @param contractFile 私桶已签文件及本次请求的短期地址，未签署时为空。
 */
public record OrderContractDetail(
        String orderNo, String contractNo, String templateCode, int versionNo, String title, String content,
        String status, int creditDays, LocalDate dueDate, BigDecimal amount, Instant signedAt,
        OrderFileReference contractFile) {}
