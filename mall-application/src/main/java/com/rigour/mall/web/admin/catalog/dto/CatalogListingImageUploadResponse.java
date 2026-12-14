package com.rigour.mall.web.admin.catalog.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 一张已上传商品效果图的结果。
 *
 * @param fileName 用于本次上传结果展示的客户端文件名
 * @param file_key 公开 COS 对象键，保存货架图片时提交该值
 * @param url 公开图片的稳定 HTTPS 预览地址，无时效签名
 * @param contentType 服务端已校验的图片 MIME 类型
 * @param sizeBytes 原始图片大小，单位为字节
 */
public record CatalogListingImageUploadResponse(
        @Schema(description = "用于本次上传结果展示的文件名") String fileName,
        @Schema(description = "公开 COS 对象键，保存货架时提交") String file_key,
        @Schema(description = "公开图片的稳定 HTTPS 预览地址") String url,
        @Schema(description = "已验证的图片 MIME 类型") String contentType,
        @Schema(description = "图片大小，单位为字节") long sizeBytes) {}
