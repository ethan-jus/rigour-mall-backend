package com.rigour.mall.supply.api;

import java.util.List;
import java.util.Set;

public interface EvidenceStore {
    record Photo(String mimeType, byte[] content) {}

    /** 保存已校验的临时图片，绑定前只有上传人可读。 */
    String upload(long actor, String mime, byte[] bytes);

    /**
     * 在已授权的单据事务内绑定本人 24 小时内上传的未使用图片。重复、失效或越权绑定失败。
     * CUSTOMER_ACCEPTANCE 的 businessId 为本仓配送批次 ID，必须提供 1 至 10 张不重复的凭证。
     */
    void bind(long actorId, List<String> keys, String type, long businessId, long warehouseId);

    /**
     * 分别按采购、调拨和客户签收的授权单元读取图片。客户签收需取仓库页和签收操作范围的交集。
     * 未绑定的图片仅上传人 24 小时内可读，越权或失效返回 404。
     */
    Photo read(long actor, String key, Set<Long> deliveryUnits, Set<Long> transferUnits, Set<Long> acceptanceUnits);
}
