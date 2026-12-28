package com.rigour.mall.usecase.hawk;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.hawk.api.HawkError;
import com.rigour.mall.hawk.api.MemberHawk;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import org.springframework.stereotype.Service;

/**
 * 会员鹰眼只读查询：始终用当前会员档案中的已核验手机号判定可管理的台球俱乐部，
 * 不接受客户端传入手机号或商城俱乐部身份；外呼放在只读会员查询之后，不占数据库写事务。
 */
@Service
public class MemberHawkQueries {
    private final CheckoutBuyerReads buyers;
    private final MemberHawk hawk;

    public MemberHawkQueries(CheckoutBuyerReads buyers, MemberHawk hawk) {
        this.buyers = buyers;
        this.hawk = hawk;
    }

    public MemberHawk.ClubPage clubs(long memberId, int page, int size) {
        PageResponse.validate(page, size);
        return hawk.clubs(memberId, verifiedPhone(memberId), page, size);
    }

    public MemberHawk.DevicePage devices(long memberId, String clubId, String keyword, int page, int size) {
        PageResponse.validate(page, size);
        return hawk.devices(memberId, verifiedPhone(memberId), clubId, keyword, page, size);
    }

    public MemberHawk.DevicePage devices(long memberId, String clubId, String keyword, String tab,
                                         String deviceId, int page, int size) {
        PageResponse.validate(page, size);
        return hawk.devices(memberId, verifiedPhone(memberId), clubId, keyword, tab, deviceId, page, size);
    }

    String verifiedPhone(long memberId) {
        var buyer = buyers.findActiveBuyer(memberId);
        if (buyer == null) {
            throw BizException.unauthorized("登录已失效，请重新登录小程序");
        }
        String phone = buyer.verifiedPhone();
        // 只有微信手机号核验写入的号码可用于判定管理关系，资料手机号或历史未核验值不能替代。
        if (phone == null || !phone.matches("1[3-9][0-9]{9}") || buyer.phoneVerifiedAt() == null) {
            throw HawkError.MEMBER_PHONE_REQUIRED.exception();
        }
        return phone;
    }
}
