package com.rigour.mall.identity.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.UserDirectory;
import com.rigour.mall.identity.api.UserInvoiceReads;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseUserDirectory implements UserDirectory {
    private final UserMapper mapper;
    private final UserInvoiceReads invoices;

    DatabaseUserDirectory(UserMapper mapper, UserInvoiceReads invoices) {
        this.mapper = mapper;
        this.invoices = invoices;
    }

    // 开发库可先运行应用再做迁移。只缓存已就绪的结果，探测异常不能当作旧库处理。
    private volatile boolean directoryReady;

    private boolean directoryReady() {
        if (!directoryReady && mapper.hasDirectoryDeletedAt()) directoryReady = true;
        return directoryReady;
    }

    private static LocalDateTime utcStart(LocalDate date) {
        return date.atStartOfDay(ZoneId.of("Asia/Shanghai")).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    private static void checkDates(UserFilter filter) {
        if (filter.regStart() != null && filter.regEnd() != null && filter.regStart().isAfter(filter.regEnd())) {
            throw BizException.badRequest("注册开始时间不能晚于结束时间");
        }
    }

    @Override
    public PageResponse<UserItem> list(UserFilter filter) {
        int page = filter.page();
        int size = filter.size();
        PageResponse.validate(page, size);
        long offset = (long) (page - 1) * size;
        checkDates(filter);
        String status = filter.status() == null ? null : filter.status().name();
        LocalDateTime regStart = filter.regStart() == null ? null : utcStart(filter.regStart());
        LocalDateTime regEnd = filter.regEnd() == null ? null : utcStart(filter.regEnd().plusDays(1));
        boolean ready = directoryReady();
        var items = mapper.selectPage(blankToNull(filter.keyword()), filter.clubId(), status, regStart, regEnd, size, offset, ready);
        long total = mapper.countPage(blankToNull(filter.keyword()), filter.clubId(), status, regStart, regEnd, ready);
        return PageResponse.of(items, total, page, size);
    }

    @Override
    public List<UserItem> exportAll(UserFilter filter) {
        checkDates(filter);
        String status = filter.status() == null ? null : filter.status().name();
        LocalDateTime regStart = filter.regStart() == null ? null : utcStart(filter.regStart());
        LocalDateTime regEnd = filter.regEnd() == null ? null : utcStart(filter.regEnd().plusDays(1));
        var rows = mapper.selectPage(blankToNull(filter.keyword()), filter.clubId(), status, regStart, regEnd, 5001, 0, directoryReady());
        if (rows.size() > 5000) throw BizException.badRequest("单次最多导出 5000 条，请缩小筛选范围");
        return rows;
    }

    @Override
    public UserSummary summary() {
        var result = mapper.selectSummary(LocalDateTime.now(ZoneOffset.UTC).minusDays(30), directoryReady());
        return result == null ? new UserSummary(0, 0, BigDecimal.ZERO, 0) : result;
    }

    @Override
    public UserDetail get(long id, int page) {
        if (page < 1) throw BizException.badRequest("页码须大于零");
        long offset = (page - 1L) * 50;
        var user = mapper.selectById(id, directoryReady());
        if (user == null) {
            throw BizException.notFound("用户不存在或已删除");
        }
        return new UserDetail(
                user,
                mapper.selectBrowseLogs(id, offset),
                mapper.selectOrders(user.userNo(), false, offset),
                mapper.selectOrders(user.userNo(), true, offset),
                mapper.selectAfterSales(user.userNo(), offset),
                invoices.forUser(user.userNo(), offset));
    }

    @Override
    @Transactional
    public UserDetail update(long id, long expectedVersion, UserUpdateCommand cmd, long operatorId) {
        if (expectedVersion < 1) {
            throw BizException.badRequest("请提供有效的记录版本号");
        }
        var existing = mapper.selectById(id, directoryReady());
        if (existing == null) {
            throw BizException.notFound("用户不存在或已删除");
        }
        String displayName = optionalText(cmd.displayName(), 128, "用户名字");
        if (cmd.verifiedPhone() != null && !cmd.verifiedPhone().equals(existing.verifiedPhone())) {
            throw BizException.badRequest("手机号须由用户本人核验，后台不可修改");
        }
        if (cmd.primaryClubId() != null && !cmd.primaryClubId().equals(existing.primaryClubId())
                && mapper.enabledClub(cmd.primaryClubId()) == null) {
            throw BizException.badRequest("请选择已启用的俱乐部");
        }
        UserStatus nextStatus = cmd.status() == null ? existing.status() : cmd.status();
        int updated = mapper.updateByVersion(
                id,
                expectedVersion,
                displayName,
                cmd.primaryClubId(),
                nextStatus.name(),
                optionalText(cmd.remark(), 500, "备注"),
                operatorId, directoryReady());
        if (updated != 1) {
            throw BizException.versionConflict("用户信息已被其他同事修改，请刷新后重试");
        }
        return get(id);
    }

    @Override
    @Transactional
    public UserItem delete(long id, long expectedVersion, long operatorId) {
        if (expectedVersion < 1) {
            throw BizException.badRequest("请提供有效的记录版本号");
        }
        if (!directoryReady()) {
            throw BizException.stateConflict("用户删除功能尚未就绪，请先完成数据库迁移 V202612171455");
        }
        var existing = mapper.selectById(id, directoryReady());
        if (existing == null) {
            throw BizException.notFound("用户不存在或已删除");
        }
        if (mapper.deleteByVersion(id, expectedVersion, operatorId) != 1) {
            throw BizException.versionConflict("用户信息已变化，请刷新后重新确认删除");
        }
        return existing;
    }

    @Override
    @Transactional
    public UserItem updateStatus(long id, long expectedVersion, UserStatus status, long operatorId) {
        if (expectedVersion < 1) {
            throw BizException.badRequest("请提供有效的记录版本号");
        }
        if (status == null) {
            throw BizException.badRequest("请指定目标用户状态");
        }
        if (mapper.selectById(id, directoryReady()) == null) {
            throw BizException.notFound("用户不存在或已删除");
        }
        int updated = mapper.updateStatusByVersion(id, expectedVersion, status.name(), operatorId, directoryReady());
        if (updated != 1) {
            throw BizException.versionConflict("用户信息已被其他同事修改，请刷新后重试");
        }
        return mapper.selectById(id, directoryReady());
    }

    private static String optionalText(String raw, int max, String label) {
        String value = blankToNull(raw);
        if (value != null && value.length() > max) {
            throw BizException.badRequest(label + "不能超过 " + max + " 个字符");
        }
        return value;
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.strip();
    }
}
