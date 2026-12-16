package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.supply.api.EvidenceStore;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseEvidence implements EvidenceStore {
    private final EvidenceMapper db;
    private final IdGenerator ids;

    DatabaseEvidence(EvidenceMapper db, IdGenerator ids) {
        this.db = db;
        this.ids = ids;
    }

    @Transactional
    public String upload(long actor, String mime, byte[] bytes) {
        db.purge(actor);
        String key = UUID.randomUUID().toString();
        db.upload(ids.nextId(), key, actor, mime, bytes);
        return key;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void bind(long actorId, List<String> keys, String type, long businessId, long warehouseId) {
        if (keys == null || keys.isEmpty()) {
            if ("CUSTOMER_ACCEPTANCE".equals(type)) {
                throw BizException.badRequest("请上传客户签收单或物流有效回单");
            }
            return;
        }
        if (keys.size() > 10) {
            throw BizException.badRequest("凭证照片最多十张");
        }
        if (keys.stream().anyMatch(key -> key == null || key.isBlank()) || new HashSet<>(keys).size() != keys.size()) {
            throw BizException.badRequest("凭证照片不能为空或重复");
        }
        // 多单争用同一组凭证时按固定顺序锁定，保留原始展示顺序。
        for (String key : keys.stream().sorted().toList()) {
            if (db.bind(actorId, key, type, businessId, warehouseId) != 1) {
                throw BizException.badRequest("凭证不可用，请重新上传");
            }
        }
    }

    public Photo read(long actor, String key, Set<Long> deliveryUnits, Set<Long> transferUnits,
                      Set<Long> acceptanceUnits) {
        var photo = db.read(actor, key, deliveryUnits, transferUnits, acceptanceUnits);
        if (photo == null) {
            throw BizException.notFound("凭证不存在或不在授权范围内");
        }
        return photo;
    }
}
