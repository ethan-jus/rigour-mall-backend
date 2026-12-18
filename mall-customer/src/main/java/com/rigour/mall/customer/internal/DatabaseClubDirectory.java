package com.rigour.mall.customer.internal;

import com.rigour.mall.customer.api.ClubDirectory;
import com.rigour.mall.customer.api.ClubInvoiceReads;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PageResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseClubDirectory implements ClubDirectory {
    private static final Set<String> VALID_LEVELS = Set.of("NORMAL", "C", "B", "A");
    private static final Set<String> RULE_LEVELS = Set.of("C", "B", "A", "D", "E", "F", "G", "H", "I", "J", "K", "Z");

    private final ClubMapper mapper;
    private final ClubInvoiceReads invoices;
    private final IdGenerator idGenerator;

    DatabaseClubDirectory(ClubMapper mapper, IdGenerator idGenerator, ClubInvoiceReads invoices) {
        this.mapper = mapper;
        this.invoices = invoices;
        this.idGenerator = idGenerator;
    }

    @Override
    public PageResponse<ClubItem> list(ClubFilter filter) {
        int page = filter.page();
        int size = filter.size();
        PageResponse.validate(page, size);
        long offset = (long) (page - 1) * size;
        String status = filter.status() == null ? null : filter.status().name();
        var items = mapper.selectPage(
                blankToNull(filter.keyword()),
                blankToNull(filter.levelCode()),
                filter.ordered(),
                blankToNull(filter.cityCode()),
                status,
                size,
                offset);
        long total = mapper.countPage(
                blankToNull(filter.keyword()),
                blankToNull(filter.levelCode()),
                filter.ordered(),
                blankToNull(filter.cityCode()),
                status);
        return PageResponse.of(items, total, page, size);
    }

    @Override
    public ClubSummary summary() {
        var result = mapper.selectSummary();
        return result == null ? new ClubSummary(0, 0, 0) : result;
    }

    @Override
    public List<ClubOption> options() {
        return mapper.selectOptions();
    }

    @Override
    public ClubDetail get(long id, int page) {
        if (page < 1) throw BizException.badRequest("页码须大于零");
        long offset = (page - 1L) * 50;
        var club = profile(id);
        return new ClubDetail(
                club,
                mapper.selectManagers(id),
                mapper.selectAttachments(id),
                mapper.selectOrders(club.clubCode(), false, offset),
                mapper.selectOrders(club.clubCode(), true, offset),
                mapper.selectAfterSales(club.clubCode(), offset),
                invoices.forClub(club.clubCode(), offset));
    }

    @Override
    public ClubItem profile(long id) {
        var club = mapper.selectById(id);
        if (club == null) throw BizException.notFound("俱乐部不存在或已删除");
        return club;
    }

    @Override
    public String regionPrefix(String province, String city, String district) {
        String prefix = mapper.regionPrefix(province, city, district);
        if (prefix == null) throw BizException.badRequest("请先选择有效的省市区");
        return prefix;
    }

    @Override
    public List<String> existingCodes(List<String> codes) {
        return codes.isEmpty() ? List.of() : mapper.existingCodes(codes);
    }

    @Override
    @Transactional
    public ClubDetail create(ClubSaveCommand cmd, long operatorId) {
        String name = requiredText(cmd.name(), 128, "俱乐部名称");
        validateRegion(cmd);
        validateManagers(cmd.managers());
        long id = idGenerator.nextId();
        String code = resolveCode(cmd.clubCode(), id);
        if (mapper.existsByCode(code)) {
            throw new BizException(ErrorCode.DUPLICATE_RESOURCE, "俱乐部编码已存在：" + code);
        }
        String level = normalizeLevel(cmd.levelCode());
        ClubStatus status = cmd.status() == null ? ClubStatus.ENABLED : cmd.status();
        mapper.insertClub(
                id,
                code,
                optionalText(cmd.coordCode(), 64, "唯一坐标 ID"),
                name,
                status.name(),
                level,
                optionalText(cmd.provinceCode(), 12, "省级区划码"),
                optionalText(cmd.cityCode(), 12, "市级区划码"),
                optionalText(cmd.districtCode(), 12, "区县区划码"),
                requiredText(cmd.detailAddress(), 255, "俱乐部详细地址"),
                optionalText(cmd.invoiceTitle(), 128, "开票抬头"),
                optionalText(cmd.taxNo(), 64, "税号"),
                optionalText(cmd.remark(), 500, "备注"),
                operatorId);
        replaceRoles(id, cmd.ownerName(), cmd.ownerPhone(), cmd.managers(), operatorId);
        replaceAttachments(id, cmd.attachments(), operatorId);
        return get(id);
    }

    @Override
    @Transactional
    public ClubDetail update(long id, long expectedVersion, ClubSaveCommand cmd, long operatorId) {
        if (expectedVersion < 1) {
            throw BizException.badRequest("请提供有效的记录版本号");
        }
        var existing = mapper.selectById(id);
        if (existing == null) {
            throw BizException.notFound("俱乐部不存在或已删除");
        }
        String name = requiredText(cmd.name(), 128, "俱乐部名称");
        validateRegion(cmd);
        validateManagers(cmd.managers());
        String level = cmd.levelCode() == null || cmd.levelCode().equals(existing.levelCode())
                ? existing.levelCode() : normalizeLevel(cmd.levelCode());
        ClubStatus status = cmd.status() == null ? existing.status() : cmd.status();
        int updated = mapper.updateClubByVersion(
                id,
                expectedVersion,
                optionalText(cmd.coordCode(), 64, "唯一坐标 ID"),
                name,
                status.name(),
                level,
                optionalText(cmd.provinceCode(), 12, "省级区划码"),
                optionalText(cmd.cityCode(), 12, "市级区划码"),
                optionalText(cmd.districtCode(), 12, "区县区划码"),
                requiredText(cmd.detailAddress(), 255, "俱乐部详细地址"),
                optionalText(cmd.invoiceTitle(), 128, "开票抬头"),
                optionalText(cmd.taxNo(), 64, "税号"),
                optionalText(cmd.remark(), 500, "备注"),
                operatorId);
        if (updated != 1) {
            throw BizException.versionConflict("俱乐部档案已被其他同事修改，请刷新后重试");
        }
        if (!level.equals(existing.levelCode())) {
            mapper.insertLevelChange(
                    idGenerator.nextId(),
                    id,
                    existing.levelCode(),
                    level,
                    "后台人工调整俱乐部等级",
                    existing.totalCompletedAmount() == null ? BigDecimal.ZERO : existing.totalCompletedAmount(),
                    operatorId);
        }
        replaceRoles(id, cmd.ownerName(), cmd.ownerPhone(), cmd.managers(), operatorId);
        if (cmd.attachments() != null) {
            replaceAttachments(id, cmd.attachments(), operatorId);
        }
        return get(id);
    }

    @Override
    @Transactional
    public ClubItem updateStatus(long id, long expectedVersion, ClubStatus status, long operatorId) {
        if (expectedVersion < 1 || status == null) {
            throw BizException.badRequest("请提供有效的版本号和目标状态");
        }
        if (mapper.selectById(id) == null) {
            throw BizException.notFound("俱乐部不存在或已删除");
        }
        int updated = mapper.updateStatusByVersion(id, expectedVersion, status.name(), operatorId);
        if (updated != 1) {
            throw BizException.versionConflict("俱乐部档案已被其他同事修改，请刷新后重试");
        }
        return mapper.selectById(id);
    }

    @Override
    @Transactional
    public void delete(long id, long expectedVersion, long operatorId) {
        if (expectedVersion < 1) {
            throw BizException.badRequest("请提供有效的记录版本号");
        }
        var existing = mapper.selectById(id);
        if (existing == null) {
            throw BizException.notFound("俱乐部不存在或已删除");
        }
        if (mapper.hasAssignedUsers(id)) {
            throw BizException.stateConflict("该俱乐部仍有指定归属的用户，请先变更用户归属");
        }
        if (mapper.countOrders(existing.clubCode()) > 0) {
            throw BizException.stateConflict("该俱乐部存在历史交易订单，不允许删除");
        }
        int deleted = mapper.softDeleteByVersion(id, expectedVersion, operatorId);
        if (deleted != 1) {
            throw BizException.versionConflict("俱乐部档案已被其他同事修改，请刷新后重试");
        }
        mapper.softDeleteRoles(id, operatorId);
        mapper.softDeleteAttachments(id, operatorId);
    }

    @Override
    public List<ClubLevelRuleItem> levelRules() {
        return mapper.selectActiveLevelRules();
    }

    @Override
    @Transactional
    public List<ClubLevelRuleItem> saveLevelRules(List<LevelRuleInput> rules, long operatorId) {
        if (rules == null || rules.isEmpty()) {
            throw BizException.badRequest("请提供有效的俱乐部等级规则");
        }
        String versionTag = "v" + Instant.now().toEpochMilli();
        var seen = new HashSet<String>();
        var amounts = new HashSet<BigDecimal>();
        mapper.retireActiveLevelRules(operatorId);
        for (var r : rules) {
            String code = r.levelCode() == null ? "" : r.levelCode().strip().toUpperCase(Locale.ROOT);
            if (!RULE_LEVELS.contains(code) || !seen.add(code)) {
                throw BizException.badRequest("等级编码无效或重复");
            }
            if (r.minCompletedAmount() == null || r.minCompletedAmount().compareTo(BigDecimal.ZERO) < 0) {
                throw BizException.badRequest(code + " 级升级门槛金额不能为负数");
            }
            if (!amounts.add(r.minCompletedAmount().stripTrailingZeros())) {
                throw BizException.badRequest("累计金额门槛不能重复");
            }
            if (r.discountRate() == null
                    || r.discountRate().compareTo(new BigDecimal("0.1000")) < 0
                    || r.discountRate().compareTo(BigDecimal.ONE) > 0) {
                throw BizException.badRequest(code + " 级折扣率必须在 0.10 至 1.00 之间");
            }
            String label = optionalText(r.levelName(), 64, "等级名称");
            mapper.insertLevelRule(
                    idGenerator.nextId(),
                    versionTag,
                    code,
                    label == null ? code + " 级俱乐部" : label,
                    r.minCompletedAmount(),
                    r.discountRate(),
                    operatorId);
        }
        return mapper.selectActiveLevelRules();
    }

    private void validateRegion(ClubSaveCommand cmd) {
        if (!mapper.validRegion(blankToNull(cmd.provinceCode()), blankToNull(cmd.cityCode()),
                blankToNull(cmd.districtCode()))) {
            throw BizException.badRequest("请选择有效且相互匹配的省、市、区县");
        }
    }

    private static void validateManagers(List<ManagerInput> managers) {
        if (managers == null || managers.isEmpty() || managers.stream().anyMatch(java.util.Objects::isNull)) {
            throw BizException.badRequest("请至少填写一位店长的姓名与电话");
        }
    }

    private void replaceRoles(
            long clubId, String ownerName, String ownerPhone, List<ManagerInput> managers, long operatorId) {
        var desired = new LinkedHashMap<String, String>();
        String owner = mobile(ownerPhone, "负责人");
        desired.put(owner, requiredText(ownerName, 80, "负责人姓名"));
        for (var m : managers) {
            String phone = mobile(m.memberPhone(), "店长");
            if (desired.putIfAbsent(phone, requiredText(m.memberName(), 80, "店长姓名")) != null) {
                throw BizException.badRequest("负责人和店长的手机号不能重复");
            }
        }
        // 修改姓名或俱乐部资料时保留原授权的用户绑定及生效时间。
        for (var row : mapper.activeRoles(clubId)) {
            String phone = row.memberPhone();
            String name = desired.remove(phone);
            if (name == null) {
                mapper.revokeRole(row.id(), operatorId);
            } else {
                String type = phone.equals(owner) ? "OWNER" : "MANAGER";
                if (!name.equals(row.memberName()) || !type.equals(row.roleType())) {
                    mapper.updateRole(row.id(), type, name, operatorId);
                }
            }
        }
        desired.forEach((phone, name) -> mapper.insertRole(idGenerator.nextId(), clubId,
                phone.equals(owner) ? "OWNER" : "MANAGER", name, phone, operatorId));
    }

    private static String mobile(String value, String role) {
        String phone = requiredText(value, 11, role + "手机号");
        if (!phone.matches("1[3-9][0-9]{9}")) throw BizException.badRequest(role + "手机号格式不正确");
        return phone;
    }

    private void replaceAttachments(long clubId, List<AttachmentInput> attachments, long operatorId) {
        mapper.softDeleteAttachments(clubId, operatorId);
        if (attachments == null) return;
        int photoCount = 0;
        for (var a : attachments) {
            String key = optionalText(a.fileKey(), 512, "附件文件Key");
            if (key == null) continue;
            String cat = a.category() == null ? "OTHER" : a.category().strip().toUpperCase(Locale.ROOT);
            if ("PHOTO".equals(cat) && ++photoCount > 5) {
                throw BizException.badRequest("俱乐部门店照片最多上传 5 张");
            }
            String fname = optionalText(a.fileName(), 200, "附件文件名");
            mapper.insertAttachment(
                    idGenerator.nextId(),
                    clubId,
                    cat,
                    fname == null ? cat : fname,
                    key,
                    operatorId);
        }
    }

    private String normalizeLevel(String raw) {
        if (raw == null || raw.isBlank()) return "NORMAL";
        String upper = raw.strip().toUpperCase(Locale.ROOT);
        if ("0".equals(upper)) return "NORMAL";
        if (!VALID_LEVELS.contains(upper) && mapper.selectActiveLevelRules().stream().noneMatch(r -> upper.equals(r.levelCode()))) {
            throw BizException.badRequest("无效的俱乐部等级：" + raw);
        }
        return upper;
    }

    private String resolveCode(String raw, long id) {
        String value = blankToNull(raw);
        if (value == null) {
            return "CLB" + id;
        }
        String normalized = value.toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z0-9][A-Z0-9_-]{1,63}")) {
            throw BizException.badRequest("俱乐部编码仅支持 2-64 位大写字母、数字、下划线或短横线");
        }
        return normalized;
    }

    private static String requiredText(String raw, int max, String label) {
        String value = blankToNull(raw);
        if (value == null || value.length() > max) {
            throw BizException.badRequest(label + "不能为空且不能超过 " + max + " 个字符");
        }
        return value;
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
