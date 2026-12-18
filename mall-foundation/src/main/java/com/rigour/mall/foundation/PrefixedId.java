package com.rigour.mall.foundation;

import java.util.OptionalLong;

/**
 * 新业务号的通用格式。所属模块决定编号前缀及 ID 来源，历史号与外部凭据不走此解析器。
 *
 * @param prefix 两个大写 ASCII 字母。
 */
public record PrefixedId(String prefix) {
    public PrefixedId {
        if (prefix == null || !prefix.matches("[A-Z]{2}")) {
            throw new IllegalArgumentException("业务前缀必须是两个大写英文字母");
        }
    }

    /** 使用已经分配的 ID，不在组装编号时再次取号。 */
    public String format(long id) {
        if (id <= 0) {
            throw new IllegalArgumentException("业务编号需要正数 ID");
        }
        return prefix + id;
    }

    /** 严格匹配指定 ID，禁止去空格、忽略大小写、补零或截取部分数字。 */
    public boolean matches(String number, long id) {
        return id > 0 && format(id).equals(number);
    }

    /** 独立流水或来源号未同时提供主键时，返回规范编号中的 ID，格式错误或溢出返回空值。 */
    public OptionalLong parse(String number) {
        if (number == null || number.length() < 3 || number.length() > 21 || !number.startsWith(prefix)) {
            return OptionalLong.empty();
        }
        try {
            long id = Long.parseLong(number, prefix.length(), number.length(), 10);
            // parseLong 也接受正号、前导零及非 ASCII 数字，必须与生成值逐字符比对。
            return matches(number, id) ? OptionalLong.of(id) : OptionalLong.empty();
        } catch (NumberFormatException invalid) {
            return OptionalLong.empty();
        }
    }
}
