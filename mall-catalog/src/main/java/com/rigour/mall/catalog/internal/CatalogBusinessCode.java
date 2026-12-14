package com.rigour.mall.catalog.internal;

import java.time.Instant;
import java.util.Locale;

/** 仿后台原型生成在售商品编号和普通商品买赠规则编号。 */
final class CatalogBusinessCode {
    /** 小程序渠道唯一公开的默认满额赠配置编号。 */
    static final String DEFAULT_PROMOTION = "PR-DEFAULT-MINI_PROGRAM";

    private CatalogBusinessCode() {}

    /**
     * 用创建时刻和已分配的持久流水生成稳定货架编号。
     *
     * @param sequence 为货架分配的全局流水，从 1 起。
     * @param createdAt 本次新增货架的时刻。
     * @return 原型格式 SAL-毫秒时间戳-十进制序列。
     */
    static String listing(long sequence, Instant createdAt) {
        return "SAL-" + createdAt.toEpochMilli() + "-" + sequence;
    }

    /**
     * 用数据库事务内分配的全局买赠流水生成普通规则编号。
     *
     * @param sequence 递增且不会重新分配的规则流水，从 1 起。
     * @return PR- 开头的规则编号，流水最少显示三位。
     */
    static String promotion(long sequence) {
        return String.format(Locale.ROOT, "PR-%03d", sequence);
    }
}
