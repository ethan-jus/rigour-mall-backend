package com.rigour.mall.web.admin.catalog.dto;

import com.rigour.mall.catalog.api.enums.ListingStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 管理端发布、取消发布或停售的请求。
 *
 * @param status 申请切换到的目标货架状态，按当前状态校验动作是否允许。
 * @param version 请求前查询得到的货架乐观锁版本，用于检测其他员工的更新。
 */
public record CatalogListingStatusRequest(
        @NotNull(message = "请选择商品状态") @Schema(description = "目标货架状态") ListingStatus status,
        @NotNull(message = "缺少版本信息，请刷新后重试") @Min(value = 1, message = "版本信息无效，请刷新后重试")
        @Schema(description = "最近查询得到的乐观锁版本") Long version) {}
