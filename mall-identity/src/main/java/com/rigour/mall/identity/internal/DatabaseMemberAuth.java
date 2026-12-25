package com.rigour.mall.identity.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PrefixedId;
import com.rigour.mall.identity.api.CustomerError;
import com.rigour.mall.identity.api.MemberAuth;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 会员微信登录建档与手机号核验：
 * 同一绑定并发首次登录依赖唯一键收敛；手机号核验按会员主键升序加锁并处理绑定迁移。
 */
@Service
class DatabaseMemberAuth implements MemberAuth {
    private static final Logger LOG = LoggerFactory.getLogger(DatabaseMemberAuth.class);
    private static final PrefixedId USER_NO = new PrefixedId("UY");
    private static final Pattern APP_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Pattern OPEN_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Pattern PHONE = Pattern.compile("1[3-9][0-9]{9}");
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
        if (identity == null || identity.appId() == null || !APP_ID.matcher(identity.appId()).matches()
                || identity.openId() == null || !OPEN_ID.matcher(identity.openId()).matches()
                || (identity.unionId() != null && !OPEN_ID.matcher(identity.unionId()).matches())) {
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
        return new WechatMember(userId, USER_NO.format(userId), null, null, null, "ACTIVE", 1, true);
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
        return snapshot(member, false);
    }

    @Override
    public PhoneVerification verifyPhone(long currentUserId, String appId, String openId, String phone) {
        if (currentUserId <= 0 || appId == null || !APP_ID.matcher(appId).matches()
                || openId == null || !OPEN_ID.matcher(openId).matches()) {
            throw CustomerError.MEMBER_WECHAT_BINDING_MISSING.exception();
        }
        if (phone == null || !PHONE.matcher(phone).matches()) {
            throw CustomerError.WECHAT_PHONE_INVALID.exception();
        }
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            try {
                PhoneVerification result = tx.execute(status ->
                        verifyPhoneInTransaction(currentUserId, appId, openId, phone));
                if (result != null) {
                    return result;
                }
            } catch (DuplicateKeyException concurrentPhoneOwner) {
                // 并发核验使手机号归属发生变化，重新读取归属后重试。
            }
        }
        throw CustomerError.MEMBER_LOGIN_CONFLICT.exception();
    }

    private PhoneVerification verifyPhoneInTransaction(long currentUserId, String appId, String openId,
                                                       String phone) {
        Long initialOwnerId = mapper.findUserIdByPhone(phone);
        MemberAuthMapper.MemberRow current;
        MemberAuthMapper.MemberRow other = null;
        if (initialOwnerId != null && initialOwnerId != currentUserId) {
            // 按会员主键升序加锁，避免双向合并死锁。
            if (initialOwnerId < currentUserId) {
                other = mapper.lockUser(initialOwnerId);
                current = mapper.lockUser(currentUserId);
            } else {
                current = mapper.lockUser(currentUserId);
                other = mapper.lockUser(initialOwnerId);
            }
        } else {
            current = mapper.lockUser(currentUserId);
        }
        var binding = mapper.lockBinding(appId, openId);
        if (current == null) {
            throw CustomerError.MEMBER_LOGIN_CONFLICT.exception();
        }
        if (!"ACTIVE".equals(current.status())) {
            throw CustomerError.MEMBER_FROZEN.exception();
        }
        if (binding == null || binding.userId() != currentUserId || !"BOUND".equals(binding.bindStatus())) {
            throw CustomerError.MEMBER_WECHAT_BINDING_MISSING.exception();
        }

        // 持锁后复核手机号归属；归属在加锁前后发生变化时重试一次。
        Long ownerId = mapper.findUserIdByPhone(phone);
        if (ownerId == null || ownerId == currentUserId) {
            if (mapper.verifyPhone(currentUserId, phone) != 1) {
                throw CustomerError.MEMBER_LOGIN_CONFLICT.exception();
            }
            var updated = mapper.lockUser(currentUserId);
            if (updated == null) {
                throw CustomerError.MEMBER_LOGIN_CONFLICT.exception();
            }
            return new PhoneVerification(snapshot(updated, false), false);
        }
        if (other == null || other.id() != ownerId) {
            return null;
        }
        if (!"ACTIVE".equals(other.status())) {
            throw CustomerError.MEMBER_FROZEN.exception();
        }
        if (mapper.countOtherBindingsForUser(other.id(), binding.id(), appId) > 0) {
            throw CustomerError.WECHAT_BINDING_CONFLICT.exception();
        }
        if (current.verifiedPhone() != null && !current.verifiedPhone().isBlank()) {
            throw CustomerError.MEMBER_PHONE_CHANGE_CONFLICT.exception();
        }
        if (mapper.moveBinding(binding.id(), other.id()) != 1
                || mapper.verifyPhone(other.id(), phone) != 1
                || mapper.bumpVersion(currentUserId) != 1) {
            throw CustomerError.MEMBER_LOGIN_CONFLICT.exception();
        }
        var merged = mapper.lockUser(other.id());
        if (merged == null) {
            throw CustomerError.MEMBER_LOGIN_CONFLICT.exception();
        }
        LOG.info("手机号核验归属迁移：原会员 {} 的当前微信绑定迁至会员 {}，手机号 {}",
                currentUserId, merged.id(), mask(phone));
        return new PhoneVerification(snapshot(merged, false), true);
    }

    @Override
    public boolean ownsBinding(long userId, String appId, String openId) {
        if (userId <= 0 || appId == null || !APP_ID.matcher(appId).matches()
                || openId == null || !OPEN_ID.matcher(openId).matches()) {
            return false;
        }
        Long owner = mapper.findBindingUserId(appId, openId);
        return owner != null && owner == userId;
    }

    @Override
    public boolean updateDisplayNameIfReplaceable(long userId, String displayName, String replaceableName) {
        if (userId <= 0 || displayName == null) {
            return false;
        }
        String normalized = displayName.strip();
        if (normalized.isEmpty() || normalized.length() > 128) {
            return false;
        }
        String normalizedReplaceable = replaceableName == null || replaceableName.isBlank()
                ? null : replaceableName.strip();
        return mapper.updateDisplayNameIfReplaceable(userId, normalized, normalizedReplaceable) == 1;
    }

    private static WechatMember snapshot(MemberAuthMapper.MemberRow member, boolean created) {
        return new WechatMember(member.id(), member.userNo(), member.displayName(), member.verifiedPhone(),
                member.phoneVerifiedAt(), member.status(), member.version(), created);
    }

    private static String mask(String phone) {
        return phone.substring(0, 3) + "****" + phone.substring(7);
    }
}
