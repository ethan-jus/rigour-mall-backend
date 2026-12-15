package com.rigour.mall.web.mini.trade;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** 购买数量必须是整数。拒绝隐式截断 1.5 箱等无效输入，以免买家确认的数量和成交不符。 */
public final class OrderQuantityDeserializer extends ValueDeserializer<Integer> {
    @Override
    public Integer deserialize(JsonParser parser, DeserializationContext context) {
        if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
            return context.reportInputMismatch(Integer.class, "购买数量必须是整数");
        }
        return parser.getIntValue();
    }
}
