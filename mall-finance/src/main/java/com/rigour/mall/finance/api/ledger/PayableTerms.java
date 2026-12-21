package com.rigour.mall.finance.api.ledger;

/**
 * 采购确认应付时的结算条件。单据号限定唯一应付，采购验收和供应商编号共同校验来源。
 *
 * @param payableNo 已存在的应付单号
 * @param purchaseNo 采购验收单号
 * @param supplierCode 供应商编号
 * @param settlementMode 结算方式编码
 * @param taxRate 税率编码，允许未填写
 * @param invoiceType 供应商票种编码，允许未填写
 */
public record PayableTerms(String payableNo, String purchaseNo, String supplierCode,
                           String settlementMode, String taxRate, String invoiceType) {
    /**
     * 仅供已鉴权的上游在应付创建事务中同步发布。相同单据相同内容幂等，冲突中止事务。
     *
     * @param terms 确认时的原始结算条件，不接受后续查询时的供应商档案代填
     * @param actorId 上游已核实的经办员工编号
     */
    public record Confirmed(PayableTerms terms, long actorId) {}
}
