package com.rigour.mall.usecase.payment;

import com.rigour.mall.customer.api.CheckoutCustomerReads;
import com.rigour.mall.identity.api.MemberAuth;
import org.springframework.stereotype.Component;

/** 根据俱乐部负责人/店长登记信息或默认规则补齐、升级会员展示名。 */
@Component
class WechatMemberNameSync {
    private static final String DEFAULT_PREFIX = "微信用户";

    private final CheckoutCustomerReads customers;
    private final MemberAuth members;

    WechatMemberNameSync(CheckoutCustomerReads customers, MemberAuth members) {
        this.customers = customers;
        this.members = members;
    }

    MemberAuth.WechatMember sync(MemberAuth.WechatMember member) {
        if (member == null || member.verifiedPhone() == null || member.verifiedPhone().length() < 4) {
            return member;
        }
        String phone = member.verifiedPhone();
        String defaultName = DEFAULT_PREFIX + phone.substring(phone.length() - 4);
        String current = member.displayName() == null ? "" : member.displayName().strip();
        boolean blank = current.isEmpty();
        boolean isDefault = current.equals(defaultName);
        if (!blank && !isDefault) {
            return member;
        }
        String clubName = normalize(customers.preferredMemberName(member.userId(), phone));
        String target = clubName != null ? clubName : (blank ? defaultName : null);
        if (target == null || target.equals(current)) {
            return member;
        }
        if (!members.updateDisplayNameIfReplaceable(member.userId(), target, defaultName)) {
            return member;
        }
        return new MemberAuth.WechatMember(member.userId(), member.userNo(), target, member.verifiedPhone(),
                member.phoneVerifiedAt(), member.status(), member.version(), member.created());
    }

    private static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
