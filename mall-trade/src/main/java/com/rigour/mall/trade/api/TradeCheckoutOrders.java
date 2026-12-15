package com.rigour.mall.trade.api;

import java.time.LocalDateTime;
import java.util.List;

/** 交易域提供的小程序销售单持久化接口。 */
public interface TradeCheckoutOrders {
    /**
     * 在买家行已锁定的下单事务内读取同一请求首次创建的订单。
     *
     * @param buyerId 已鉴权且锁定的下单用户 ID。
     * @param requestKey 由用户 ID 与原请求键构成的 SHA-256 十六进制摘要。
     * @return 已保存的请求摘要及原始创建结果，未成交时为空。
     */
    OrderSubmissionClaim find(long buyerId, String requestKey);

    /**
     * 在同一买家锁下检查预结算令牌是否已用于一笔成功订单。
     *
     * @param buyerId 已鉴权且锁定的下单用户 ID。
     * @param quoteTokenHash 预结算令牌的 SHA-256 十六进制摘要。
     * @return 此买家已有订单使用该令牌时为 true。
     */
    boolean hasUsedQuote(long buyerId, String quoteTokenHash);

    /**
     * 获取指定时刻已生效的支付策略。
     *
     * @param now 查询时刻，UTC 时间。
     * @return 最近已生效的策略，没有记录时返回缺省 30 分钟。
     */
    TradePaymentPolicy paymentPolicy(LocalDateTime now);

    /**
     * 在下单事务中将本买家的有效负责人审批单次绑定到新订单。
     *
     * @param orderId 本次同事务内新建的销售单 ID。
     * @param buyerId 已鉴权且锁定的下单用户 ID。
     * @param clubId 下单俱乐部 ID。
     * @param ownerPhone 当前负责人手机号。
     * @param quoteTokenHash 本次预结算令牌的 SHA-256 十六进制摘要。
     * @param approvalTokenHash 负责人核验批准令牌的 SHA-256 十六进制摘要。
     */
    void bindApproval(long orderId, long buyerId, long clubId, String ownerPhone, String quoteTokenHash,
                      String approvalTokenHash);

    /**
     * 报价前批量校验当前采购单是否含有全部实购行，且行已选中并有足量基础件数。
     *
     * @param buyerId 已鉴权的下单用户 ID。
     * @param clubId 俱乐部采购场景的俱乐部 ID，个人采购单为空。
     * @param items 已按成交售卖单位换算基础件数，且没有重复货架的实购行。
     */
    void validateCart(long buyerId, Long clubId, List<OrderSubmissionItem> items);

    /**
     * 在同一买家锁下按货架和 SKU 批量扣减选中的足量采购单行，任一行变化时整体失败。
     *
     * @param buyerId 已鉴权且锁定的下单用户 ID。
     * @param clubId 俱乐部采购场景的俱乐部 ID，个人购物车为空。
     * @param items 已成功复核且没有重复货架的订单实购行。
     */
    void removeFromCart(long buyerId, Long clubId, List<OrderSubmissionItem> items);

    /**
     * 在买家已锁定、幂等及报价已核验的事务中首次保存销售单及全部交易快照。
     *
     * @param draft 不可变的服务端结算结果及操作所需的已校验快照。
     * @return 本次首次创建的订单编号、初始版本及金额。
     * @throws org.springframework.dao.DuplicateKeyException 订单号、请求键或令牌摘要碰到数据库唯一约束。
     */
    OrderSubmissionReceipt create(OrderSubmissionDraft draft);
}
