package com.rigour.mall.identity.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PrefixedId;
import com.rigour.mall.identity.api.CustomerError;
import com.rigour.mall.identity.api.MemberAuth;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 会员微信登录建档：同一绑定并发首次登录依赖唯一键收敛，不产生重复会员。 */
@Service
class DatabaseMemberAuth implements MemberAuth {
    private static final PrefixedId USER_NO = new PrefixedId("UY");
    private static final int MAX_ATTEMPTS = 2;

    private final MemberAuthMapper mapper;
    private final IdGenerator ids;
    private final TransactionTemplate tx;

    DatabaseMemberAuth(MemberAuthMapper mapper, IdGenerator ids, PlatformTransactionManager transactions) {
        this.mapper = mapper;
        this.ids = ids;
        this.tx = new TransactionTemplate(transactions);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public WechatMember loginByWechat(WechatIdentity identity) {
        if (identity == null || identity.appId() == null || !identity.appId().matches("[A-Za-z0-9_-]{1,64}")
                || identity.openId() == null || !identity.openId().matches("[A-Za-z0-9_-]{1,128}")
                || (identity.unionId() != null && !identity.unionId().matches("[A-Za-z0-9_-]{1,128}"))) {
            throw BizException.badRequest("微信身份参数无效");
        }
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            try {
                WechatMember member = tx.execute(status -> loginInTransaction(identity));
                if (member != null) {
                    return member;
                }
            } catch (DuplicateKeyException concurrentFirstLogin) {
                // 另一并发请求已插入该 openid 绑定，重新读取即可命中同一会员。
            }
        }
        throw CustomerError.MEMBER_LOGIN_CONFLICT.exception();
    }

    private WechatMember loginInTransaction(WechatIdentity identity) {
        var binding = mapper.lockBinding(identity.appId(), identity.openId());
        if (binding != null) {
            if (!"BOUND".equals(binding.bindStatus())) {
                mapper.reactivateBinding(binding.id(), identity.unionId());
            }
            return existingMember(binding.userId());
        }
        long userId = ids.nextId();
        if (mapper.insertUser(userId, USER_NO.format(userId)) != 1
                || mapper.insertBinding(ids.nextId(), userId, identity.appId(), identity.openId(),
                identity.unionId()) != 1) {
            throw CustomerError.MEMBER_LOGIN_CONFLICT.exception();
        }
        return new WechatMember(userId, USER_NO.format(userId), null, null, "ACTIVE", 1, true);
    }

    private WechatMember existingMember(long userId) {
        var member = mapper.lockUser(userId);
        if (member == null) {
            throw CustomerError.MEMBER_LOGIN_CONFLICT.exception();
        }
        if (!"ACTIVE".equals(member.status())) {
            throw CustomerError.MEMBER_FROZEN.exception();
        }
        mapper.touchLogin(member.id());
        return new WechatMember(member.id(), member.userNo(), member.displayName(), member.verifiedPhone(),
                member.status(), member.version(), false);
    }
}
