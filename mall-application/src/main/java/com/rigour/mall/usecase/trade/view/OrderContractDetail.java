package com.rigour.mall.usecase.trade.view;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 订单授权范围内的原版合同内容及本次读取的已签文件。
 *
 * @param orderNo 订单编号。
 * @param contractNo 合同编号。
 * @param templateCode 下单时使用的合同模板编码。
 * @param versionNo 模板版本号。
 * @param title 合同标题。
 * @param content 按原单快照展开的正文。
 * @param unresolvedVariables 无可信快照值的原模板变量名。
 * @param status 当前签署状态。
 * @param creditDays 成交时约定的账期天数。
 * @param dueDate 按下单日期确定的到期日。
 * @param amount 合同金额，单位为元。
 * @param signedAt 合同签署时间。
 * @param sealUrl 当前合同版本电子章的临时地址，只有授权人员可查看。
 * @param contractFile 私桶已签文件及本次请求的短期地址，未签署时为空。
 */
public record OrderContractDetail(
        String orderNo, String contractNo, String templateCode, int versionNo, String title, String content,
        List<String> unresolvedVariables,
        String status, int creditDays, LocalDate dueDate, BigDecimal amount, Instant signedAt,
        OrderFileReference contractFile, String sealUrl) {}
