package com.rigour.mall.contract.api;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 订单签约事实和授权后用于访问的文件引用。
 *
 * @param contractNo 电子合同业务编号。
 * @param status 实际签约状态。
 * @param signedAt 实际签署生效时间，UTC。
 * @param signedPdfKey 已签合同私有 COS 对象键。
 * @param dueDate 合同记录到期日。
 */
public record OrderAgreementRead(
        String contractNo,
        String status,
        LocalDateTime signedAt,
        String signedPdfKey,
        LocalDate dueDate) {}
