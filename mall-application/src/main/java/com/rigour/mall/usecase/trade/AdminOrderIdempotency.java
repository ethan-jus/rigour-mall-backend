package com.rigour.mall.usecase.trade;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.trade.api.AdminOrderRequestFact;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** 按员工、操作和请求键复用同库持久化的首次成功响应。 */
@Component
public class AdminOrderIdempotency {
    private static final Pattern REQUEST_KEY = Pattern.compile("[!-~]{1,128}");

    private final TradeOrderAdministration trade;
    private final ObjectMapper json;

    /** 仅首次执行成功、提交事务前发布。与请求记录同事务，不传递原始请求、凭证和联系方式。 */
    public record OrderOperation(String action, String orderNo, Object result) {}

    private final org.springframework.context.ApplicationEventPublisher events;

    AdminOrderIdempotency(TradeOrderAdministration trade, ObjectMapper json,
                          org.springframework.context.ApplicationEventPublisher events) {
        this.events = events;
        this.trade = trade;
        this.json = json;
    }

    /** 调用方开启事务并完成鉴权，按业务动作隔离订单与财务写请求。同键异参拒绝处理。 */
    public <T> T run(long actorId, String action, String key, Object request, Class<T> type, Supplier<T> operation) {
        var reserved = reserve(actorId, action, key, request);
        if (reserved.resultJson() != null) {
            return json.readValue(reserved.resultJson(), type);
        }
        T result = operation.get();
        if (("AF_WAREHOUSE_CHECK_STAFF".equals(action) || "AF_APPLY_STAFF".equals(action))
                && request instanceof java.util.List<?> args && args.getFirst() instanceof String orderNo) {
            events.publishEvent(new OrderOperation(action, orderNo, result));
        }
        trade.completeRequest(actorId, action, key, json.writeValueAsString(result));
        return result;
    }

    /** 预检复用原幂等规则。调用方须回滚本次短事务，未完成的请求不会留下占位记录。 */
    public <T> T replay(long actorId, String action, String key, Object request, Class<T> type) {
        var reserved = reserve(actorId, action, key, request);
        return reserved.resultJson() == null ? null : json.readValue(reserved.resultJson(), type);
    }

    private AdminOrderRequestFact reserve(long actorId, String action, String key, Object request) {
        if (key == null || !REQUEST_KEY.matcher(key).matches()) {
            throw BizException.badRequest("Idempotency-Key", "提交请求号无效，请刷新页面后重新提交");
        }
        String hash = digest(json.writeValueAsBytes(request));
        var reserved = trade.reserveRequest(actorId, action, key, hash);
        if (reserved == null) {
            throw new IllegalStateException("后台业务请求占位失败");
        }
        if (!hash.equals(reserved.requestHash())) {
            throw new BizException(ErrorCode.IDEMPOTENCY_KEY_REUSED, "该请求号已用于不同操作内容，请刷新并核对原操作结果");
        }
        return reserved;
    }

    private static String digest(byte[] request) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(request));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 不可用", impossible);
        }
    }
}
