package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.IdGenerator;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
class FulfillmentRequests {
    private final FulfillmentMapper db;
    private final IdGenerator ids;
    private final ObjectMapper json;

    FulfillmentRequests(FulfillmentMapper db, IdGenerator ids, ObjectMapper json) {
        this.db = db;
        this.ids = ids;
        this.json = json;
    }

    // 请求键与业务号各自唯一。占位、业务写入和结果快照共享外层事务，失败时重试仍可执行。
    <T> Result<T> run(String action, String key, String business, Long actor, Object payload, Class<T> type,
              Supplier<T> operation) {
        if (key == null || !key.matches("[!-~]{1,128}")) {
            throw BizException.badRequest("请求键必须为 1 至 128 个可见 ASCII 字符");
        }
        String hash = hash(payload);
        db.claim(ids.nextId(), action, key, business, hash, actor);
        var request = db.request(action, key);
        if (request == null) {
            throw BizException.stateConflict("该单据已使用其他请求键办理");
        }
        if (!hash.equals(request.hash())) {
            throw new BizException(ErrorCode.IDEMPOTENCY_KEY_REUSED, "该请求键已用于不同的履约内容");
        }
        if (request.result() != null) {
            return new Result<>(snapshot(request.result(), type), true);
        }
        T result = operation.get();
        if (db.complete(request.id(), json.writeValueAsString(result)) != 1) {
            throw BizException.stateConflict("履约请求结果已变更");
        }
        return new Result<>(result, false);
    }

    <T> T snapshot(String result, Class<T> type) {
        return json.readValue(result, type);
    }

    record Result<T>(T data, boolean replay) {}

    private String hash(Object value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 不可用", impossible);
        }
    }
}
