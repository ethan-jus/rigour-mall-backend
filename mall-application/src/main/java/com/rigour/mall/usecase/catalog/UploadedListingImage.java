package com.rigour.mall.usecase.catalog;

/**
 * 一张写入公开 COS 的效果图。
 *
 * @param fileName 上传结果展示的文件名
 * @param objectKey COS 中的公开对象键
 * @param publicUrl 从公开图片交付地址生成的稳定 HTTPS URL
 * @param contentType 已验证的图片 MIME 类型
 * @param sizeBytes 已上传图片字节数
 */
public record UploadedListingImage(
        String fileName, String objectKey, String publicUrl, String contentType, long sizeBytes) {}
