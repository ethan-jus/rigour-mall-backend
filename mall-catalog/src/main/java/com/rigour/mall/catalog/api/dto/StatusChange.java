package com.rigour.mall.catalog.api.dto;

import com.rigour.mall.catalog.api.enums.ListingAction;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import java.time.Instant;
import java.util.List;

/**
 * 货架发布、取消发布或停售后的操作结果。
 *
 * @param saleProductNo 本次操作对应的货架业务编号。
 * @param status 操作完成时返回的货架状态。
 * @param version 操作结果对应的货架乐观锁版本。
 * @param allowedActions 结合返回状态和员工权限计算的后续可操作项。
 * @param changedAt 保存操作结果时的货架最近更新时间，按 UTC 返回。
 */
public record StatusChange(
        String saleProductNo, ListingStatus status, long version, List<ListingAction> allowedActions, Instant changedAt) {}
