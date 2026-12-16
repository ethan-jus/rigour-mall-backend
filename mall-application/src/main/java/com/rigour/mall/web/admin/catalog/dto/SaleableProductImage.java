package com.rigour.mall.web.admin.catalog.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 选品时可复用的商品主档公图，保存时只提交对象键。 */
public record SaleableProductImage(
        @Schema(description = "主档效果图的公桶对象键") String file_key,
        @Schema(description = "使用当前环境公桶域名生成的预览地址") String url) {}
