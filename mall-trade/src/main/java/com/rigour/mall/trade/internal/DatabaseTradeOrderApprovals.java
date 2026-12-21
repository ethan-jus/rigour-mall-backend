package com.rigour.mall.trade.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.trade.api.TradeOrderApprovals;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseTradeOrderApprovals implements TradeOrderApprovals {
    private final OrderApprovalMapper mapper;
    private final IdGenerator ids;

    DatabaseTradeOrderApprovals(OrderApprovalMapper mapper, IdGenerator ids) {
        this.mapper = mapper;
        this.ids = ids;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void sent(Scope scope, String challengeNo, String codeHash, LocalDateTime expiresAt) {
        if (challengeNo == null || !challengeNo.matches("[a-f0-9]{32}")) {
            throw BizException.stateConflict("下单验证编号无效，请重新获取验证码");
        }
        // 第一次发送可以没有旧记录。替换挑战和插入须同事务，渠道失败不得先销毁旧授权。
        mapper.expire(scope);
        if (mapper.insertChallenge(ids.nextId(), scope, challengeNo, codeHash, expiresAt) != 1) {
            throw BizException.stateConflict("报价已失效或已提交，请先核对原订单");
        }
    }

    @Override
    public LocalDateTime activeUntil(Scope scope, String challengeNo) {
        var expiry = mapper.activeUntil(scope, challengeNo);
        if (expiry == null) {
            throw new BizException(ErrorCode.ORDER_APPROVAL_TOKEN_INVALID, "本次验证已失效，请重新获取验证码");
        }
        return expiry;
    }

    @Override
    @Transactional
    public LocalDateTime verify(Scope scope, String challengeNo, String codeHash, String approvalTokenHash) {
        // 凭证摘要由服务端按本挑战和输入码确定性生成，响应丢失时仍返回原凭证，不能延长有效期。
        mapper.approve(scope, challengeNo, codeHash, approvalTokenHash);
        var expiry = mapper.verifiedUntil(scope, approvalTokenHash);
        if (expiry == null) {
            throw new BizException(ErrorCode.ORDER_APPROVAL_TOKEN_INVALID, "验证码错误或已失效，请使用最新短信验证码");
        }
        return expiry;
    }

    @Override
    public void requireVerified(String userNo, String clubCode, String ownerPhone, String quoteTokenHash, String approvalTokenHash) {
        if (mapper.verifiedUntil(new Scope(userNo, clubCode, ownerPhone, quoteTokenHash), approvalTokenHash) == null) {
            throw new BizException(ErrorCode.ORDER_APPROVAL_TOKEN_INVALID, "负责人验证已失效或不适用于本次报价，请重新验证");
        }
    }
}
