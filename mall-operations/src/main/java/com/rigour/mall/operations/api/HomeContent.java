package com.rigour.mall.operations.api;

import java.util.regex.Pattern;

/** 首页图文内容的共享安全规则。时间、目标与图片资格由各自用例校验。 */
public final class HomeContent {
    private static final Pattern UNSAFE = Pattern.compile("(?i)<[/!a-z?][^>]*>|\\[[^\\]]*]\\s*\\(");

    private HomeContent() {}

    public static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    public static int length(String value) {
        return value.codePointCount(0, value.length());
    }

    /** 纯文本正文：非空、最多 20000 码点，禁止 HTML 与图文链接。 */
    public static boolean validContent(String content) {
        return !blank(content) && length(content) <= 20000 && !UNSAFE.matcher(content).find();
    }

    public static boolean validTitle(String title) {
        return !blank(title) && length(title) <= 100;
    }
}
