package com.rigour.mall.catalog.internal.model;

import com.rigour.mall.catalog.api.enums.ListingStatus;
import java.time.LocalDateTime;

/**
 * 货架写请求的幂等记录与已保存结果。
 *
 * @param requestHash 归一化后的业务入参 SHA-256 摘要，校验同一请求键对应相同内容。
 * @param saleProductNo 成功结果关联的货架业务编号，请求刚占位时为空。
 * @param resultVersion 首次成功时的货架版本，请求刚占位时为空。
 * @param resultStatus 首次成功时的货架状态，请求刚占位时为空。
 * @param changedAt 首次成功结果中的货架最近更新时间，UTC 时间，请求刚占位时为空。
 */
public record RequestRow(String requestHash, String saleProductNo, Long resultVersion, ListingStatus resultStatus,
                  LocalDateTime changedAt) {}
