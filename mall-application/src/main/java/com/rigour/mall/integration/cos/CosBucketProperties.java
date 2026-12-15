package com.rigour.mall.integration.cos;

import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 一类 COS 存储桶与其独立授权配置。
 *
 * @param enabled 是否启用本存储桶角色
 * @param bucket COS 完整存储桶名，含 APPID 后缀
 * @param region COS 地域，例如 ap-beijing
 * @param secretId 本存储桶角色使用的腾讯云凭证 ID
 * @param secretKey 用于 COS 请求签名的敏感密钥
 * @param sessionToken 使用临时凭证时随请求携带的安全令牌
 * @param keyPrefix 商城可访问的对象键命名空间，采用相对路径
 * @param deliveryBaseUrl 公有文件的 HTTPS 交付地址，私有桶留空
 */
public record CosBucketProperties(
        @DefaultValue("false") boolean enabled,
        String bucket,
        String region,
        String secretId,
        String secretKey,
        String sessionToken,
        String keyPrefix,
        String deliveryBaseUrl) {

    @Override
    public String toString() {
        return "CosBucketProperties[enabled=" + enabled + "]";
    }
}
