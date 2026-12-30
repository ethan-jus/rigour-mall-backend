package com.rigour.mall.contract.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 销售订单与签约时引用的合同版本，不随模板变更切换。
 *
 * @param orderNo 销售订单号。
 * @param contractNo 合同业务编号。
 * @param templateCode 成交时的模板编码。
 * @param versionNo 合同引用的模板版本。
 * @param title 合同标题。
 * @param content 签署时已展开的正文，历史无快照时为当时版本的模板正文。
 * @param status 合同履行状态。
 * @param creditDays 成交时锁定的账期自然日数。
 * @param dueDate 北京时间口径的到期日期。
 * @param amount 签约金额，人民币元。
 * @param signedPdfKey 私桶已签合同的对象键，仅供授权后的应用服务签名。
 * @param sealFileKey 本单签署快照留存的章，不能用模板章补填。
 * @param signedAt 签署时间，未签署时为空。
 * @param signedSnapshot 已冻结签署原文时为真，不可再次展开变量。
 * @param partyAName 已签快照中的采购主体，不取当前主档。
 * @param partyBName 已签快照中的销售主体。
 * @param signerName 本次签署的甲方经办人。
 * @param signatureFileKey 归属及摘要复核用的私桶手签键，不得直接返回。
 * @param receivableOnly 仅本次签约明确按应收结算，旧单仍须核对预占。
 * @param termsStart 已签全文中模板条款起点，旧合同为空。
 * @param detailsStart 已签全文中成交明细起点，旧合同为空。
 * @param signatureDigest 签署留档记录的图片摘要。
 */
public record OrderContractView(
        String orderNo,
        String contractNo,
        String templateCode,
        int versionNo,
        String title,
        String content,
        String status,
        int creditDays,
        LocalDate dueDate,
        BigDecimal amount,
        Instant signedAt,
        String signedPdfKey,
        String sealFileKey,
        boolean signedSnapshot,
        String partyAName, String partyBName, String signerName,
        String signatureFileKey, String signatureDigest, boolean receivableOnly,
        Integer termsStart, Integer detailsStart) {}
