package com.rigour.mall.foundation;

import java.util.Optional;

/** 小程序商品公开图片地址解析。仅允许已配置的公开前缀，无需访问对象存储。 */
@FunctionalInterface
public interface PublicImageUrls {
    /** 根据对象键返回稳定公开地址，无法安全解析时返回空。 */
    Optional<String> publicImageUrl(String objectKey);

    /** 发布时重新校验已保存的对象键，禁止将历史私有文件或其他环境的图片用于小程序。 */
    default void requirePublicImageReference(String objectKey) {
        if (publicImageUrl(objectKey).isEmpty()) {
            throw BizException.badRequest("效果图不属于当前商城公桶，请重新上传");
        }
    }
}
