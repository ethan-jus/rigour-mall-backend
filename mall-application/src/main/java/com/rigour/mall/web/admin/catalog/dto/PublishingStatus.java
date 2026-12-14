package com.rigour.mall.web.admin.catalog.dto;

/** 在售商品在当前渠道的发布状态。 */
public enum PublishingStatus {
    /** 当前已发布到小程序。 */
    PUBLISHED,
    /** 尚未发布、已取消发布或已停售。 */
    UNPUBLISHED
}
