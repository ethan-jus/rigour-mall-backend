package com.rigour.mall.usecase.dictionary;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DictionaryAdmin {
    public record Group(long id, String code, String name, String remark, boolean enabled, long version) {}
    public record Item(long id, String code, String label, int sortOrder, boolean enabled, long version, Integer days) {}
    public record View(Group group, boolean fixed, int codeLimit, List<Item> items) {}
    public record GroupInput(String code, String name, String remark, Boolean enabled, Long version) {}
    public record ItemInput(String code, String label, Integer sortOrder, Boolean enabled, Long version, Integer days) {}

    // 这些值参与流程判断或有专门的枚举约束，不能任意增加或停用。
    private static final Set<String> FIXED = Set.of("unit_kind", "club_level", "user_status", "club_tier",
            "faq_category", "supplier_status", "sale_uom");
    private final DictionaryAdminMapper mapper;
    private final IdGenerator ids;
    private final StaffPlatform staff;

    DictionaryAdmin(DictionaryAdminMapper mapper, IdGenerator ids, StaffPlatform staff) {
        this.mapper = mapper;
        this.ids = ids;
        this.staff = staff;
    }

    static int limit(String code) {
        return switch (code) {
            case "tax_rate", "sale_uom" -> 16;
            case "supplier_type", "supplier_source", "supplier_level", "supplier_contact_type", "supplier_cert_type",
                    "settlement_mode", "invoice_type", "delivery_mode", "product_unit", "product_aux_unit" -> 32;
            default -> 64;
        };
    }

    private boolean visible(Actor actor, Group g) {
        return SystemDictionaries.visible(actor, g.code());
    }

    private boolean fixed(Group g) {
        return FIXED.contains(g.code()) || SystemDictionaries.fixed(g.code());
    }

    public List<View> list(Actor actor) {
        var items = mapper.items(null);
        return mapper.groups().stream().filter(g -> visible(actor, g))
                .map(g -> new View(g, fixed(g), limit(g.code()), items.stream().filter(r -> r.groupId() == g.id())
                        .map(Row::item).toList())).toList();
    }

    public record Row(long groupId, long id, String code, String label, int sortOrder, boolean enabled,
                      long version, Integer days) {
        Item item() { return new Item(id, code, label, sortOrder, enabled, version, days); }
    }

    private Group lock(Actor actor, long id) {
        Group group = mapper.lock(id);
        if (group == null || !visible(actor, group)) throw BizException.notFound("字典不存在或无权访问");
        return group;
    }

    private static String text(String value, int max, String field) {
        if (value == null || value.isBlank() || value.strip().length() > max || value.strip().matches("(?s).*\\p{Cntrl}.*")) {
            throw BizException.badRequest(field + "不能为空、包含控制字符或超过 " + max + " 个字符");
        }
        return value.strip();
    }

    private static void check(Actor actor, Long version, long actual, boolean before, boolean after, boolean fixed) {
        if (version == null || version != actual) throw BizException.versionConflict("内容已更新，请刷新后重试");
        if (before != after) {
            if (fixed) throw BizException.stateConflict("系统流程使用的字典及其选项不能启停");
            require(actor, "status");
        }
    }

    private static void require(Actor actor, String action) {
        if (!actor.access().permissions().containsKey("dictionaries." + action)) {
            throw BizException.forbidden("没有该字典操作权限");
        }
    }

    @Transactional
    public long saveGroup(Actor actor, Long id, GroupInput input) {
        boolean creating = id == null;
        String code = text(input.code(), 64, "字典编码");
        if (!code.matches("[a-z][a-z0-9_.-]{0,63}")) throw BizException.badRequest("字典编码请使用小写字母开头的英文编码");
        String name = text(input.name(), 80, "字典名称");
        String remark = input.remark() == null ? "" : input.remark().strip();
        if (remark.length() > 255 || input.enabled() == null) throw BizException.badRequest("请检查备注长度和状态");
        if (id == null) {
            require(actor, "create");
            if (SystemDictionaries.BANNER_CODES.contains(code)) {
                throw BizException.stateConflict("首页 Banner 流程字典由系统初始化");
            }
            if (!input.enabled()) require(actor, "status");
            id = ids.nextId();
            mapper.insertGroup(id, code, name, remark, input.enabled(), actor.access().id());
        } else {
            Group old = lock(actor, id);
            if (!old.code().equals(code)) throw BizException.badRequest("字典编码不可修改");
            check(actor, input.version(), old.version(), old.enabled(), input.enabled(), fixed(old));
            if (old.enabled() == input.enabled() || !old.name().equals(name) || !remark.equals(old.remark() == null ? "" : old.remark())) require(actor, "edit");
            mapper.updateGroup(id, name, remark, input.enabled(), actor.access().id());
        }
        staff.record(actor, "数据字典", creating ? "新增字典" : "维护字典", code + " · " + name + (input.enabled() ? " · 启用" : " · 停用"), true);
        return id;
    }

    @Transactional
    public long saveItem(Actor actor, long groupId, Long id, ItemInput input) {
        Group group = lock(actor, groupId);
        String code = text(input.code(), limit(group.code()), "选项编码");
        String label = text(input.label(), 128, "选项名称");
        if (input.enabled() == null || input.sortOrder() == null || input.sortOrder() < 0 || input.sortOrder() > 999999) {
            throw BizException.badRequest("请检查状态及排序，排序应在 0 至 999999 之间");
        }
        if (group.code().equals("settlement_mode")) {
            if (input.days() == null || input.days() < 0 || input.days() > 3650) throw BizException.badRequest("账期须为 0 至 3650 天");
        } else if (input.days() != null) throw BizException.badRequest("仅结算方式可设置账期");
        if (id == null) {
            require(actor, "create");
            if (!group.enabled()) throw BizException.stateConflict("请先启用字典");
            if (fixed(group)) throw BizException.stateConflict("流程字典不允许新增选项");
            if (!input.enabled()) require(actor, "status");
        } else {
            Row old = mapper.items(groupId).stream().filter(r -> r.id() == id.longValue()).findFirst()
                    .orElseThrow(() -> BizException.notFound("字典项不存在"));
            if (!old.code().equals(code)) throw BizException.badRequest("选项编码不可修改");
            check(actor, input.version(), old.version(), old.enabled(), input.enabled(), fixed(group));
            if (old.enabled() == input.enabled() || !old.label().equals(label) || old.sortOrder() != input.sortOrder()
                    || !java.util.Objects.equals(old.days(), input.days())) require(actor, "edit");
        }
        if (mapper.duplicate(groupId, id, code, label)) throw BizException.duplicate("组内编码或名称已存在，包括停用项");
        long key = id == null ? ids.nextId() : id;
        Item item = new Item(key, code, label, input.sortOrder(), input.enabled(), 1, input.days());
        if (id == null) mapper.insertItem(group, item, actor.access().id());
        else mapper.updateItem(group, item, actor.access().id());
        staff.record(actor, "数据字典", id == null ? "新增字典项" : "维护字典项",
                group.code() + " / " + code + " · " + label + (item.enabled() ? " · 启用" : " · 停用"), true);
        return key;
    }
}
