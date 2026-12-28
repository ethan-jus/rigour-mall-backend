package com.rigour.mall.integration.hawk;

import static com.rigour.mall.integration.hawk.HawkTransport.failure;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.hawk.api.HawkDashboard.Club;
import com.rigour.mall.hawk.api.HawkDashboard.Device;
import com.rigour.mall.hawk.api.HawkError;
import com.rigour.mall.hawk.api.MemberHawk;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** 会员范围只读查询客户端。只映射协议白名单字段，手机号仅写入签名正文，不写日志。 */
@Component
final class MemberHawkClient implements MemberHawk {
    private static final int KEYWORD_LIMIT = 64;
    private final HawkTransport transport;
    private final ObjectMapper json;

    MemberHawkClient(HawkTransport transport, ObjectMapper json) {
        this.transport = transport;
        this.json = json;
    }

    @Override
    public ClubPage clubs(long memberId, String verifiedPhone, int page, int size) {
        ObjectNode query = query(verifiedPhone, page, size);
        JsonNode data = transport.postMember("clubs", memberId, query);
        long total = total(data, page, size);
        List<Club> rows = rows(data, Club.class);
        for (Club row : rows) {
            if (!validId(row.clubId()) || row.deviceCount() < 0 || row.purchaseCount() < 0 || row.rentCount() < 0
                    || row.onlineCount() < 0 || row.unknownOwnershipCount() < 0) {
                throw failure();
            }
        }
        return new ClubPage(rows, total, page, size);
    }

    @Override
    public DevicePage devices(long memberId, String verifiedPhone, String clubId, String keyword,
                              String tab, String deviceId, int page, int size) {
        if (!validId(clubId)) {
            throw BizException.badRequest("请选择有效的俱乐部");
        }
        ObjectNode query = query(verifiedPhone, page, size).put("clubId", clubId);
        if (tab != null) {
            if (!List.of("purchase", "rent", "afterSale", "all").contains(tab)) {
                throw BizException.badRequest("设备筛选无效");
            }
            query.put("tab", tab);
        }
        if (deviceId != null) {
            if (!validId(deviceId)) {
                throw BizException.badRequest("设备 ID 无效");
            }
            query.put("deviceId", deviceId);
        }
        if (keyword != null && !keyword.isBlank()) {
            if (keyword.length() > KEYWORD_LIMIT || keyword.chars().anyMatch(Character::isISOControl)) {
                throw BizException.badRequest("搜索词最多 64 字且不能含控制字符");
            }
            query.put("keyword", keyword.strip());
        }
        JsonNode data = transport.postMember("devices", memberId, query);
        long total = total(data, page, size);
        List<Device> rows = rows(data, Device.class);
        for (Device row : rows) {
            // 只接受当前请求俱乐部的设备，避免上游串店或字段残缺时跨店展示。
            if ((deviceId != null && !deviceId.equals(row.deviceId())) || !clubId.equals(row.clubId()) || !validId(row.deviceId())
                    || (row.status() != null && (row.status() < 0 || row.status() > 2))
                    || (row.onlineSeconds() != null && row.onlineSeconds() < 0)) {
                throw failure();
            }
        }
        return new DevicePage(rows, total, page, size);
    }

    /** 与微信手机号核验一致，仅接受 11 位大陆手机号；不能把资料手机号当作已核验号码。 */
    private ObjectNode query(String verifiedPhone, int page, int size) {
        if (verifiedPhone == null || !verifiedPhone.matches("1[3-9][0-9]{9}")) {
            throw HawkError.MEMBER_PHONE_REQUIRED.exception();
        }
        PageResponse.validate(page, size);
        return json.createObjectNode().put("phone", verifiedPhone)
                .put("pageNum", page).put("pageSize", size);
    }

    private long total(JsonNode data, int page, int size) {
        JsonNode count = data.path("total");
        JsonNode items = data.path("items");
        if (!count.isIntegralNumber() || !count.canConvertToLong() || count.asLong() < 0 || !items.isArray()
                || !data.path("pageNum").isIntegralNumber() || data.get("pageNum").asLong() != page
                || !data.path("pageSize").isIntegralNumber() || data.get("pageSize").asLong() != size) {
            throw failure();
        }
        long total = count.asLong();
        if (items.size() != Math.min(size, Math.max(0L, total - (page - 1L) * size))) {
            throw failure();
        }
        return total;
    }

    private <T> List<T> rows(JsonNode data, Class<T> type) {
        try {
            JsonNode items = data.path("items");
            List<T> rows = new ArrayList<>(items.size());
            for (JsonNode item : items) {
                if (!item.isObject()) {
                    throw failure();
                }
                rows.add(json.treeToValue(item, type));
            }
            return List.copyOf(rows);
        } catch (JacksonException e) {
            throw failure();
        }
    }

    private boolean validId(String value) {
        return value != null && value.matches("[1-9][0-9]{0,9}") && Long.parseLong(value) <= Integer.MAX_VALUE;
    }
}
