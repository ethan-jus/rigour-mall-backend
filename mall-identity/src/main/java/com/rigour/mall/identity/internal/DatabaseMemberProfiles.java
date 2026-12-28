package com.rigour.mall.identity.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.MemberProfiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseMemberProfiles implements MemberProfiles {
    private final MemberProfileMapper mapper;

    DatabaseMemberProfiles(MemberProfileMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Profile get(long userId, boolean lock) {
        var profile = mapper.find(userId, lock);
        if (profile == null) {
            throw BizException.unauthorized("会员已失效，请重新登录");
        }
        return profile;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void save(long userId, Profile profile) {
        if (mapper.update(userId, profile) != 1) {
            throw BizException.stateConflict("会员状态已变化，请刷新后重试");
        }
    }
}
