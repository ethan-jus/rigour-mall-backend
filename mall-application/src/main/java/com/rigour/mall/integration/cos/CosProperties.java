package com.rigour.mall.integration.cos;

import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 商城对象存储配置。
 *
 * @param publicBucket 商品图及允许公开的业务文件共用的存储桶
 * @param privateBucket 仅通过短时签名访问的私有存储桶
 * @param publicFilePrefix 与商品图分开的通用公开文件目录
 * @param allowFixtureReferences 仅用于本地隔离测试，允许 COS 未启用时保留已有图片键
 * @param miniDisplayDomains 允许公开上传的小程序展示业务域，未配置时禁止通用公桶上传
 */
@ConfigurationProperties(prefix = "mall.cos")
public record CosProperties(
        @DefaultValue CosBucketProperties publicBucket,
        @DefaultValue CosBucketProperties privateBucket,
        String publicFilePrefix,
        @DefaultValue("false") boolean allowFixtureReferences,
        Set<String> miniDisplayDomains) {
    public CosProperties {
        miniDisplayDomains = miniDisplayDomains == null ? Set.of() : Set.copyOf(miniDisplayDomains);
    }
}
