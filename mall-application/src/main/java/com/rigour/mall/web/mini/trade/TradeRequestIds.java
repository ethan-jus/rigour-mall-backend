package com.rigour.mall.web.mini.trade;

import com.rigour.mall.trade.api.TradeError;
import java.util.regex.Pattern;

/** 采购、预结算及下单共用的编号校验。19 位十进制串仍可能超过 long 上限。 */
final class TradeRequestIds {
    private static final Pattern POSITIVE = Pattern.compile("[1-9][0-9]{0,18}");

    private TradeRequestIds() {}

    static Long club(String value) {
        return value == null ? null : positive(value, "clubId", TradeError.CLUB_ID_INVALID);
    }

    static long positive(String value, String field, TradeError error) {
        if (value == null || !POSITIVE.matcher(value).matches()) {
            throw error.field(field);
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException outOfRange) {
            throw error.field(field);
        }
    }
}
