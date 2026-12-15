package com.rigour.mall.supply.api;

import java.util.List;
import java.util.Set;

public interface EvidenceStore {
    record Photo(String mimeType, byte[] content) {}

    /** 保存已校验的临时图片，绑定前只有上传人可读。 */
    String upload(long actor, String mime, byte[] bytes);

    /** 在单据事务内绑定本人上传的未使用图片。重复或越权绑定失败。 */
    void bind(long actorId, List<String> keys, String type, long businessId, long warehouseId);

    /** 校验单据及仓库权限后读取图片，越权和过期返回 404。 */
    Photo read(long actor, String key, Set<Long> deliveryUnits, Set<Long> transferUnits);
}
