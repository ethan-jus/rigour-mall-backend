package com.rigour.mall.web.mini.trade;

import com.rigour.mall.foundation.BizException;
import java.util.regex.Pattern;

/** 采购、预结算及下单共用的编号校验。19 位十进制串仍可能超过 long 上限。 */
final class TradeRequestIds {
    private static final Pattern POSITIVE = Pattern.compile("[1-9][0-9]{0,18}");

    private TradeRequestIds() {}

    static Long club(String value) {
        return value == null ? null : positive(value, "clubId", "俱乐部编号无效，请重新选择俱乐部");
    }

    static long positive(String value, String field, String message) {
        if (value == null || !POSITIVE.matcher(value).matches()) {
            throw BizException.badRequest(field, message);
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException outOfRange) {
            throw BizException.badRequest(field, message);
        }
    }
}
