package com.rigour.mall.trade.api;

import java.time.Instant;
import java.util.List;

/** 仓储或物流验真、鉴权并锁定订单后，在同一事务内回写一批最终签收结果。 */
public interface TradeOrderAcceptances {
    /** 首次登记返回 true，同一批完全相同的重试返回 false。拒收不计入已签收量。 */
    boolean recordAcceptance(Acceptance receipt);

    /** 由应用层通过会员接口核对本人身份，避免交易模块直接访问账号表。 */
    interface BuyerVerification {
        /** 有效会员 ID 是否对应订单冻结的用户编号。 */
        boolean matches(long id, String userNo);
    }

    /** 有效签收来源。 */
    enum Mode {
        /** 下单客户本人主动确认。 */
        BUYER_CONFIRM,
        /** 由员工登记线下凭证。 */
        STAFF_PROOF,
        /** 已经由物流侧验真的承运商回执。 */
        LOGISTICS
    }

    /**
     * @param orderNo 销售订单号
     * @param shipmentNo 全局唯一的实际配送批次号，每批只允许一份最终回执
     * @param acceptanceNo 签收业务方的唯一回执编号
     * @param acceptMode 客户确认、线下凭证或物流签收
     * @param confirmerId 下单人或经授权的线下员工 ID，物流系统回传时为空
     * @param acceptedAt 实际签收或拒收时间，UTC，存储精确到微秒
     * @param proofKeys 已验证属于本批的私桶凭证对象键，不接收访问地址
     * @param lines 本批全部实发来源行，员工登记每行实签与拒收之和必须等于本批实发，其他渠道不足部分记短收
     */
    record Acceptance(String orderNo, String shipmentNo, String acceptanceNo, Mode acceptMode, Long confirmerId, Instant acceptedAt,
                      List<String> proofKeys, List<AcceptedLine> lines) {}

    /** 来源类型 SALE 实购或 GIFT 赠品、成交行 ID、本次实签件数、本次拒收件数。 */
    record AcceptedLine(String itemKind, long lineId, int acceptedQty, int rejectedQty) {}
}
