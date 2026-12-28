package com.rigour.mall.integration.hawk;

import static com.rigour.mall.integration.hawk.HawkTransport.failure;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.hawk.api.HawkDashboard;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** 仅映射白名单字段。拒绝范围不符或不完整的上游结果，以免跨店展示或导出残缺文件。 */
@Component
final class HawkClient implements HawkDashboard {
    private static final int EXPORT_LIMIT = 5000;
    private final HawkTransport transport;
    private final ObjectMapper json;

    HawkClient(HawkTransport transport, ObjectMapper json) {
        this.transport = transport;
        this.json = json;
    }

    Page<Club, HawkClubSummary> clubs(long actorId, String keyword, int page, int size, boolean export) {
        return clubs(actorId, keyword, null, page, size, export);
    }

    @Override
    public Page<Club, HawkClubSummary> clubs(long actorId, String keyword, ClubFilter filter,
            int page, int size, boolean export) {
        var query = query(keyword, page, size, export);
        if (filter != null) {
            optional(query, "region", filter.region());
            optional(query, "device", filter.device());
            optional(query, "hasDevices", filter.hasDevices());
            String hasDevices = query.path("hasDevices").asString("");
            if ((!hasDevices.isEmpty() && !List.of("YES", "NO").contains(hasDevices))
                    || ("NO".equals(hasDevices) && query.has("device"))) {
                throw BizException.badRequest("设备筛选条件不合法");
            }
        }
        var result = load("clubs", actorId, query, Club.class, HawkClubSummary.class);
        if (result.summary().clubCount() != result.total()
                || result.items().stream().anyMatch(c -> !validId(c.clubId()))) {
            throw failure();
        }
        return result;
    }

    @Override
    public Page<Device, Void> devices(long actorId, String clubId, String keyword, int page, int size) {
        if (!validId(clubId)) {
            throw BizException.badRequest("请选择有效的台球俱乐部");
        }
        var query = query(keyword, page, size, false).put("clubId", clubId);
        var result = load("devices", actorId, query, Device.class, Void.class);
        for (var row : result.items()) {
            if (!clubId.equals(row.clubId()) || !validId(row.deviceId())
                    || (row.status() != null && (row.status() < 0 || row.status() > 2))
                    || (row.onlineSeconds() != null && row.onlineSeconds() < 0)) {
                throw failure();
            }
        }
        return result;
    }

    Page<User, HawkUserSummary> users(long actorId, String keyword, int page, int size, boolean export) {
        return users(actorId, keyword, null, page, size, export);
    }

    @Override
    public Page<User, HawkUserSummary> users(long actorId, String keyword, UserFilter filter,
            int page, int size, boolean export) {
        var query = query(keyword, page, size, export);
        if (filter != null) {
            optional(query, "userName", filter.userName());
            optional(query, "phone", filter.phone());
            optional(query, "latestClub", filter.latestClub());
            optional(query, "device", filter.device());
            if (query.has("phone") && !query.get("phone").asString().matches("[0-9]{11}")) {
                throw BizException.badRequest("请输入完整11位手机号");
            }
            if (filter.fromDate() != null && filter.toDate() != null && filter.fromDate().isAfter(filter.toDate())) {
                throw BizException.badRequest("开始日期不得晚于结束日期");
            }
            if (filter.fromDate() != null) {
                query.put("fromDate", filter.fromDate().toString());
            }
            if (filter.toDate() != null) {
                query.put("toDate", filter.toDate().toString());
            }
        }
        var result = load("users", actorId, query, User.class, HawkUserSummary.class);
        if (result.summary().userCount() != result.total()) {
            throw failure();
        }
        for (var row : result.items()) {
            if (!validUser(row.userId()) || (row.maskedPhone() != null
                    && !row.maskedPhone().matches("[0-9]{0,3}[*]{4,}[0-9]{0,4}"))) {
                throw failure();
            }
        }
        return result;
    }

    @Override
    public Page<Activity, Void> activities(long actorId, String userId, String clubId, String deviceId,
                                          Mode mode, int page, int size) {
        var query = query(null, page, size, false);
        if (validUser(userId) && clubId == null && deviceId == null) {
            query.put("userId", userId);
        } else if (userId == null && validId(clubId) && validId(deviceId)) {
            query.put("clubId", clubId).put("deviceId", deviceId);
        } else {
            throw BizException.badRequest("请按用户或俱乐部下的设备查询活动");
        }
        if (mode != null) {
            query.put("mode", mode.name());
        }
        var result = load("activities", actorId, query, Activity.class, Void.class);
        for (var row : result.items()) {
            if (row.mode() == null || row.endedAt() == null || (mode != null && mode != row.mode())
                    || (userId != null && !userId.equals(row.userId()))
                    || (deviceId != null && (!deviceId.equals(row.deviceId()) || !clubId.equals(row.clubId())))) {
                throw failure();
            }
        }
        return result;
    }

    private void optional(ObjectNode query, String key, String value) {
        if (value != null && !value.isBlank()) {
            if (value.length() > 64 || value.chars().anyMatch(Character::isISOControl)) {
                throw BizException.badRequest("筛选项最多 64 字且不能含控制字符");
            }
            query.put(key, value.strip());
        }
    }

    private boolean validId(String value) {
        return value != null && value.matches("[1-9][0-9]{0,9}") && Long.parseLong(value) <= Integer.MAX_VALUE;
    }

    private boolean validUser(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{1,36}");
    }

    private ObjectNode query(String keyword, int page, int size, boolean export) {
        PageResponse.validate(page, size);
        var query = json.createObjectNode().put("pageNum", page).put("pageSize", size);
        if (keyword != null && !keyword.isBlank()) {
            if (keyword.length() > 64 || keyword.chars().anyMatch(Character::isISOControl)) {
                throw BizException.badRequest("搜索词最多 64 字且不能含控制字符");
            }
            query.put("keyword", keyword.strip());
        }
        if (export) {
            query.put("export", true);
        }
        return query;
    }

    private <T, S> Page<T, S> load(String resource, long actorId, ObjectNode query, Class<T> row, Class<S> summary) {
        JsonNode data = transport.post(resource, actorId, query);
        int page = query.get("pageNum").asInt();
        int size = query.has("export") ? EXPORT_LIMIT : query.get("pageSize").asInt();
        JsonNode count = data.path("total");
        JsonNode items = data.path("items");
        if (!count.isIntegralNumber() || !count.canConvertToLong() || count.asLong() < 0 || !items.isArray()
                || !data.path("pageNum").isIntegralNumber() || data.get("pageNum").asLong() != page
                || !data.path("pageSize").isIntegralNumber() || data.get("pageSize").asLong() != size
                || (summary != Void.class && !data.path("summary").isObject())) {
            throw failure();
        }
        long total = count.asLong();
        if (query.has("export") && total > EXPORT_LIMIT) {
            throw BizException.badRequest("导出超过 5000 行，请缩小筛选范围");
        }
        if (items.size() != Math.min(size, Math.max(0L, total - (page - 1L) * size))) {
            throw failure();
        }
        try {
            List<T> rows = new ArrayList<>(items.size());
            for (JsonNode item : items) {
                if (!item.isObject()) {
                    throw failure();
                }
                rows.add(json.treeToValue(item, row));
            }
            S stats = summary == Void.class ? null : json.treeToValue(data.get("summary"), summary);
            return new Page<>(List.copyOf(rows), total, page, size, stats);
        } catch (JacksonException e) {
            throw failure();
        }
    }

    @Override
    public Page<Player, Void> players(long actorId, String clubId, String deviceId, int page, int size) {
        if (!validId(clubId) || !validId(deviceId)) {
            throw BizException.badRequest("请选择有效门店与设备");
        }
        var query = query(null, page, size, false).put("clubId", clubId).put("deviceId", deviceId);
        var result = load("players", actorId, query, Player.class, Void.class);
        for (var row : result.items()) {
            if (!clubId.equals(row.clubId()) || !deviceId.equals(row.deviceId()) || !validUser(row.userId())
                    || (row.maskedPhone() != null && !row.maskedPhone().matches("[0-9]{3}[*]{4}[0-9]{4}"))
                    || row.activityCount() == null || row.activityCount() < 1 || row.lastPlayedAt() == null) {
                throw failure();
            }
        }
        return result;
    }

    @Override
    public Page<StatusEvent, Void> statusEvents(long actorId, String clubId, String deviceId, int page, int size) {
        if (!validId(clubId) || !validId(deviceId)) {
            throw BizException.badRequest("请选择有效门店与设备");
        }
        var query = query(null, page, size, false).put("clubId", clubId).put("deviceId", deviceId);
        var result = load("status-events", actorId, query, StatusEvent.class, Void.class);
        for (var row : result.items()) {
            if (!clubId.equals(row.clubId()) || !deviceId.equals(row.deviceId())
                    || row.changedAt() == null || row.newStatus() == null || row.newStatus() < 0 || row.newStatus() > 3
                    || (!"REPORT".equals(row.source()) && !"TIMEOUT".equals(row.source()))) {
                throw failure();
            }
        }
        return result;
    }

    @Override
    public Page<Renewal, Void> renewals(long actorId, String clubId, String deviceId, int page, int size) {
        if (!validId(clubId) || !validId(deviceId)) {
            throw BizException.badRequest("请选择有效门店与设备");
        }
        var query = query(null, page, size, false).put("clubId", clubId).put("deviceId", deviceId);
        var result = load("renewals", actorId, query, Renewal.class, Void.class);
        for (var row : result.items()) {
            if (!clubId.equals(row.clubId()) || !deviceId.equals(row.deviceId())) {
                throw failure();
            }
        }
        return result;
    }
}
