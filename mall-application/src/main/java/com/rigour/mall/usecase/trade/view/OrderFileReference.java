package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
/**
 * 经过业务权限核验的媒体链接。
 *
 * @param file_key 对象的稳定引用键。
 * @param url 本次临时 URL，未配置时为空。
 */
public record OrderFileReference(
        @Schema(description = "对象的稳定引用键。") String file_key,
        @Schema(description = "本次临时 URL，未配置时为空。") String url) {}
