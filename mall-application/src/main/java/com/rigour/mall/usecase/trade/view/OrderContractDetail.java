package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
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
 * @param effectiveAt 账期合同约定的生效时间，取订单创建时间。
 * @param signedAt 合同签署时间。
 * @param sealUnavailable 已获授权的本单电子章暂时无法加载。
 * @param sealUrl 本单签署时留存的电子章临时地址，未留档或未授权时为空。
 * @param contractFile 私桶已签文件及本次请求的短期地址，未签署时为空。
 * @param creditLimit 签约时的本店额度上限，历史未留存时为空。
 * @param partyAName 甲方签约主体快照。
 * @param partyBName 乙方签约主体快照。
 * @param signerName 甲方签署人快照。
 * @param hasSignature 本合同有归属、摘要可核对的甲方手签留档。独立于合同状态。
 * @param signatureUrl 本次查看的手签临时地址。未留档、归属不符或暂不可读时为空。
 */
public record OrderContractDetail(
        String orderNo, String contractNo, String templateCode, int versionNo, String title, String content,
        List<String> unresolvedVariables,
        String status, int creditDays, LocalDate dueDate, BigDecimal amount,
        @Schema(description = "账期合同约定生效起点，取本单创建时间（UTC），不代表已签署。") Instant effectiveAt,
        @Schema(description = "实际签署时间（UTC），未签署时为空。") Instant signedAt,
        OrderFileReference contractFile, String sealUrl, boolean sealUnavailable, String partyAName, String partyBName,
        @Schema(description = "本单签署时的俱乐部额度上限（元），历史未留存时为空。") BigDecimal creditLimit,
        String signerName, boolean hasSignature, String signatureUrl) {}
