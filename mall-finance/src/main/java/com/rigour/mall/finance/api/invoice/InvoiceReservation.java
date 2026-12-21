package com.rigour.mall.finance.api.invoice;

import java.math.BigDecimal;

/**
 * 订单仍在申请中或未冲销的开票金额。
 *
 * @param orderNo 销售订单编号。
 * @param amount 不可重复申请的占用金额。
 * @param userNo 申请会员编号，断开的历史关联可空。
 * @param clubCode 申请时俱乐部编号，个人单为空。
 * @param allocationValid 占用为正数，且每张已开蓝票均能核对本单唯一、足额的分摊。
 */
public record InvoiceReservation(
        String orderNo,
        BigDecimal amount,
        boolean allocationValid, String userNo, String clubCode) {}
