package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.supply.api.EvidenceStore;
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
        if (keys == null) {
            return;
        }
        if (keys.size() > 10) {
            throw BizException.badRequest("凭证照片最多十张");
        }
        // 绑定时重新核对上传人与未使用状态，避免替换文件键或复用其他单据的图片。
        for (String key : keys) {
            if (db.bind(actorId, key, type, businessId, warehouseId) != 1) {
                throw BizException.badRequest("凭证不可用，请重新上传");
            }
        }
    }

    public Photo read(long actor, String key, Set<Long> deliveryUnits, Set<Long> transferUnits) {
        var photo = db.read(actor, key, deliveryUnits, transferUnits);
        if (photo == null) {
            throw BizException.notFound("凭证不存在或不在授权范围内");
        }
        return photo;
    }
}
