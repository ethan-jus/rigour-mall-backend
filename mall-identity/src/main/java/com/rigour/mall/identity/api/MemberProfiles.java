package com.rigour.mall.identity.api;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 小程序当前会员的个人资料，手机号仅供核验采购权限和本人查看。 */
public interface MemberProfiles {
    record Profile(long id, String displayName, String verifiedPhone, LocalDateTime phoneVerifiedAt, String bio,
                   String gender, LocalDate birthday, String province, String city, String district,
                   Long primaryClubId, String avatarKey) {
        public Profile withAvatar(String key) {
            return new Profile(id, displayName, verifiedPhone, phoneVerifiedAt, bio, gender, birthday,
                    province, city, district, primaryClubId, key);
        }
    }

    /** 读取已认证会员，写入前须在同一事务内加锁。会员失效时拒绝访问。 */
    Profile get(long userId, boolean lock);

    /** 保存锁定后的完整资料，调用方须先核验新归属。手机号和会话版本不参与更新。 */
    void save(long userId, Profile profile);
}
