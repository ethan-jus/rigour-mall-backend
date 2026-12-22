package com.rigour.mall.trade.internal;

import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderApprovals;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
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
            throw TradeError.APPROVAL_REFERENCE_INVALID.exception();
        }
        // 第一次发送可以没有旧记录。替换挑战和插入须同事务，渠道失败不得先销毁旧授权。
        mapper.expire(scope);
        if (mapper.insertChallenge(ids.nextId(), scope, challengeNo, codeHash, expiresAt) != 1) {
            throw TradeError.APPROVAL_QUOTE_EXPIRED.exception();
        }
    }

    @Override
    public LocalDateTime activeUntil(Scope scope, String challengeNo) {
        var expiry = mapper.activeUntil(scope, challengeNo);
        if (expired(expiry)) {
            throw TradeError.APPROVAL_EXPIRED.exception();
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
            checkClock(mapper, scope, approvalTokenHash);
            throw TradeError.APPROVAL_CODE_INVALID.exception();
        }
        // 在原核验事务内复核，应用侧期限已过时回滚本次核验，不能因数据库慢钟延长授权。
        if (expired(expiry)) {
            throw TradeError.APPROVAL_EXPIRED.exception();
        }
        return expiry;
    }

    static void checkClock(OrderApprovalMapper mapper, Scope scope, String hash) {
        if (mapper.verificationAhead(scope, hash, LocalDateTime.now(ZoneOffset.UTC))) {
            throw TradeError.APPROVAL_TIME_PENDING.exception();
        }
    }

    private static boolean expired(LocalDateTime expiry) {
        return expiry == null || !expiry.isAfter(LocalDateTime.now(ZoneOffset.UTC));
    }

    @Override
    public void requireVerified(String userNo, String clubCode, String ownerPhone, String quoteTokenHash, String approvalTokenHash) {
        var scope = new Scope(userNo, clubCode, ownerPhone, quoteTokenHash);
        if (expired(mapper.verifiedUntil(scope, approvalTokenHash))) {
            checkClock(mapper, scope, approvalTokenHash);
            throw TradeError.APPROVAL_SCOPE_MISMATCH.exception();
        }
    }
}
