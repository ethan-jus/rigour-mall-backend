package com.rigour.mall.trade.api;

import java.time.LocalDateTime;

/** 负责人验证码签发与核验，凭证只在建单事务中由 TradeCheckoutOrders.bindApproval 消费。 */
public interface TradeOrderApprovals {
    /** 仅在短信渠道接受后登记新挑战并作废同一买家同报价的未使用挑战。仅接收摘要，截止时间按 UTC。 */
    void sent(Scope scope, String challengeNo, String codeHash, LocalDateTime expiresAt);

    /** 冷却期重试沿用原挑战的 UTC 截止时间，不按剩余报价时间重新计算。 */
    LocalDateTime activeUntil(Scope scope, String challengeNo);

    /** 对有效挑战签发一次性凭证。同一正确验证码在消费前可恢复同一凭证，其余请求均拒绝。 */
    LocalDateTime verify(Scope scope, String challengeNo, String codeHash, String approvalTokenHash);

    /** 签署前只读复核负责人验证，失效、已绑定或与当前报价不匹配均拒绝，不替代建单时的原子消费。 */
    void requireVerified(String userNo, String clubCode, String ownerPhone, String quoteTokenHash, String approvalTokenHash);

    /** 所有字段均来自鉴权会员、本次报价及当前有效主档。 */
    record Scope(String userNo, String clubCode, String ownerPhone, String quoteTokenHash) {
        @Override
        public String toString() {
            return "Scope[redacted]";
        }
    }
}
