package com.rigour.mall.identity.api;

import com.rigour.mall.foundation.BusinessError;
import com.rigour.mall.foundation.ErrorCode;

/** 会员登录、微信绑定与手机号核验错误。编号独立于声明顺序，会员端与管理端共用同一编号。 */
public enum CustomerError implements BusinessError {
    WECHAT_LOGIN_INVALID(ErrorCode.INVALID_PARAMETER, "76000001", "微信登录凭证无效，请重新授权登录"),
    WECHAT_LOGIN_UNAVAILABLE(ErrorCode.WECHAT_UPSTREAM_FAILURE, "76000002", "微信登录服务暂不可用，请稍后重试"),
    MEMBER_FROZEN(ErrorCode.FORBIDDEN, "76000003", "会员账号已被冻结，请联系客服处理"),
    MEMBER_WECHAT_BINDING_MISSING(ErrorCode.UNAUTHENTICATED, "76000004", "登录状态缺少微信身份，请重新登录小程序"),
    WECHAT_BINDING_CONFLICT(ErrorCode.STATE_CONFLICT, "76000005", "该手机号已绑定其他微信或账号存在归属争议，请联系客服处理"),
    MEMBER_PHONE_CHANGE_CONFLICT(ErrorCode.STATE_CONFLICT, "76000006", "当前会员已核验其他手机号，请联系客服处理"),
    WECHAT_PHONE_INVALID(ErrorCode.INVALID_PARAMETER, "76000007", "仅支持中国大陆手机号快速验证"),
    WECHAT_PHONE_UNAVAILABLE(ErrorCode.WECHAT_UPSTREAM_FAILURE, "76000008", "微信手机号验证服务暂不可用，请稍后重试"),
    WECHAT_MINI_DISABLED(ErrorCode.WECHAT_UNAVAILABLE, "76000009", "微信登录能力尚未开通"),
    MEMBER_LOGIN_CONFLICT(ErrorCode.STATE_CONFLICT, "76000010", "会员登录状态冲突，请稍后重试"),
    WECHAT_PHONE_CODE_INVALID(ErrorCode.INVALID_PARAMETER, "76000011", "微信手机号授权凭证无效，请重新授权");

    private final ErrorCode code;
    private final String number;
    private final String detail;

    CustomerError(ErrorCode code, String number, String detail) {
        this.code = code;
        this.number = number;
        this.detail = detail;
    }

    @Override
    public ErrorCode code() {
        return code;
    }

    @Override
    public String number() {
        return number;
    }

    @Override
    public String detail() {
        return detail;
    }
}
