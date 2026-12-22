package com.rigour.mall.hawk.api;

import com.rigour.mall.foundation.BusinessError;
import com.rigour.mall.foundation.ErrorCode;

/** 鹰眼会员范围只读查询的业务原因。编号独立于枚举顺序，HTTP 状态由 ErrorCode 决定。 */
public enum HawkError implements BusinessError {
    /** 会员未在微信侧完成手机号核验，不能按手机号判定可管理的台球俱乐部。 */
    MEMBER_PHONE_REQUIRED("77000001", ErrorCode.FORBIDDEN, "请先核验手机号后再查看设备"),
    /** 目标俱乐部不在当前会员有效管理的范围内，与俱乐部不存在使用同一结果避免枚举。 */
    MEMBER_CLUB_NOT_VISIBLE("77000002", ErrorCode.NOT_FOUND, "未找到该俱乐部或无权查看");

    private final String number;
    private final ErrorCode code;
    private final String detail;

    HawkError(String number, ErrorCode code, String detail) {
        this.number = number;
        this.code = code;
        this.detail = detail;
    }

    @Override
    public String number() {
        return number;
    }

    @Override
    public ErrorCode code() {
        return code;
    }

    @Override
    public String detail() {
        return detail;
    }
}
