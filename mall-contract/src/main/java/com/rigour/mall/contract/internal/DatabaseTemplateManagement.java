package com.rigour.mall.contract.internal;

import com.rigour.mall.contract.api.ContractError;
import com.rigour.mall.contract.api.OrderContractView;
import com.rigour.mall.contract.api.TemplateEdition;
import com.rigour.mall.contract.api.TemplateManagement;
import com.rigour.mall.contract.api.TemplateProfile;
import com.rigour.mall.contract.api.TemplateState;
import com.rigour.mall.contract.internal.model.TemplateDraft;
import com.rigour.mall.contract.internal.model.TemplateRow;
import com.rigour.mall.foundation.IdGenerator;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 分离确认和生效，旧合同永远按原版本回查。 */
@Service
class DatabaseTemplateManagement implements TemplateManagement {
    private static final List<String> VARIABLES = List.of("合同编号", "订单编号", "俱乐部名称", "用户姓名", "联系电话",
            "商品明细", "商品数量", "品类", "订单金额", "应付金额", "已收金额", "未付金额", "账期天数",
            "账期到期日", "收货地址", "签署时间", "签收时间", "账期额度", "提醒天数", "自动签收小时");
    private static final Pattern PLACEHOLDER = Pattern.compile("[{][{]([^{}]+)[}][}]");
    private final TemplateManagementMapper mapper;
    private final IdGenerator ids;

    DatabaseTemplateManagement(TemplateManagementMapper mapper, IdGenerator ids) {
        this.mapper = mapper;
        this.ids = ids;
    }

    @Override
    @Transactional
    public void ensureProfiles(Map<String, String> titles, long actorId) {
        if (titles.isEmpty()) return;
        var existing = mapper.existingCodes(titles.keySet());
        var rows = titles.entrySet().stream().filter(e -> !existing.contains(e.getKey()))
                .map(e -> new TemplateManagementMapper.NewProfile(ids.nextId(), e.getKey(), e.getValue())).toList();
        if (!rows.isEmpty() && mapper.insertProfiles(rows, actorId) != rows.size()) {
            throw ContractError.TEMPLATE_CREATE_FAILED.exception();
        }
    }

    @Override
    public long profileId(String templateCode) {
        var id = mapper.profileId(templateCode);
        if (id == null) throw ContractError.TEMPLATE_NOT_FOUND.exception();
        return id;
    }

    @Override
    public List<TemplateProfile> profiles() {
        return mapper.profiles(null).stream().collect(Collectors.groupingBy(TemplateRow::templateCode,
                LinkedHashMap::new, Collectors.toList())).values().stream().map(DatabaseTemplateManagement::view).toList();
    }

    @Override
    public TemplateProfile profile(String code) {
        return view(mapper.profiles(code));
    }

    @Override
    public TemplateEdition edition(String code, long id) {
        var row = mapper.edition(code, id);
        if (row == null) {
            throw ContractError.TEMPLATE_VERSION_NOT_FOUND.exception();
        }
        return edition(row);
    }

    @Override
    @Transactional
    public TemplateProfile confirm(String code, int version, String content, String sellerName, String sealImage,
                                   boolean removeSeal, long actor) {
        String body = normalize(content);
        advance(code, version, actor);
        var versions = mapper.profiles(code);
        var current = view(versions);
        var prior = current.candidate() == null ? current.active() : current.candidate();
        // 旧版调用方省略乙方时，先沿用待生效版，再沿用生效版。仅首次配置使用商城默认值。
        String seller = normalizeSeller(sellerName, prior);
        if (prior != null && prior.content().equals(body) && seller.equals(prior.sellerName()) && sealImage == null
                && !(removeSeal && prior.sealFileKey() != null)) {
            throw ContractError.TEMPLATE_UNCHANGED.exception();
        }
        // 对象键只来自后端受控上传。移除只影响新版本，既有版本保留签章。
        if (sealImage == null && !removeSeal && prior != null) {
            sealImage = versions.stream().filter(row -> row.id().toString().equals(prior.versionId()))
                    .findFirst().map(TemplateRow::sealImage).orElse(null);
        }
        mapper.withdraw(code, TemplateState.DRAFT.name(), actor);
        var draft = new TemplateDraft(ids.nextId(), code, mapper.nextVersion(code), current.title(), body, seller,
                sealImage, TemplateState.DRAFT.name(), actor);
        if (mapper.insert(draft) != 1) {
            throw ContractError.DRAFT_SAVE_FAILED.exception();
        }
        return profile(code);
    }

    @Override
    @Transactional
    public TemplateProfile publish(String code, int version, long id, long actor) {
        advance(code, version, actor);
        // 两个更新共享主档锁。错用其他模板、已替换或已生效的版本会回滚整个操作。
        mapper.withdraw(code, TemplateState.ACTIVE.name(), actor);
        if (mapper.activate(code, id, actor) != 1) {
            throw ContractError.TEMPLATE_UNCONFIRMED.exception();
        }
        return profile(code);
    }

    @Override
    public String referenceTemplateCode(String orderNo) {
        String code = mapper.referenceTemplateCode(orderNo);
        if (code == null || code.isBlank()) {
            throw ContractError.ORDER_CONTRACT_MISSING.exception();
        }
        return code;
    }

    @Override
    public OrderContractView agreement(String orderNo) {
        var result = mapper.agreement(orderNo);
        if (result == null) {
            throw ContractError.ORDER_CONTRACT_MISSING.exception();
        }
        return result;
    }

    private void advance(String code, int version, long actor) {
        if (mapper.advance(code, version, actor) != 1) {
            throw ContractError.TEMPLATE_STALE.exception();
        }
    }

    private static String normalizeSeller(String requested, TemplateEdition prior) {
        if (requested == null) return prior == null ? "瑞盖体育商城" : prior.sellerName();
        String name = requested.strip();
        if (requested.length() > 200 || name.codePoints().allMatch(Character::isSpaceChar)
                || requested.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                || c == 0x2028 || c == 0x2029)) {
            throw ContractError.TEMPLATE_SELLER_INVALID.field("sellerName");
        }
        return name;
    }

    private static String normalize(String content) {
        if (content == null || content.isBlank() || content.length() > 50000) {
            throw ContractError.TEMPLATE_LENGTH_INVALID.field("content");
        }
        var matcher = PLACEHOLDER.matcher(content);
        while (matcher.find()) {
            if (!VARIABLES.contains(matcher.group(1))) {
                throw ContractError.TEMPLATE_VARIABLE_UNKNOWN.field("content");
            }
        }
        var plain = matcher.replaceAll("");
        if (plain.contains("{{") || plain.contains("}}")) {
            throw ContractError.TEMPLATE_VARIABLE_INVALID.field("content");
        }
        return content.strip();
    }

    private static TemplateProfile view(List<TemplateRow> rows) {
        if (rows.isEmpty()) {
            throw ContractError.TEMPLATE_NOT_FOUND.exception();
        }
        var profile = rows.getFirst();
        return new TemplateProfile(profile.templateCode(), profile.title(), profile.version(),
                byState(rows, TemplateState.ACTIVE), byState(rows, TemplateState.DRAFT), VARIABLES, false);
    }

    private static TemplateEdition byState(List<TemplateRow> rows, TemplateState state) {
        return rows.stream().filter(row -> row.status() == state).findFirst()
                .map(DatabaseTemplateManagement::edition).orElse(null);
    }

    private static TemplateEdition edition(TemplateRow row) {
        return new TemplateEdition(row.id().toString(), row.versionNo(), row.status(), row.contentHtml(), row.sellerName(),
                row.sealImageKey(), row.activatedAt() == null ? null : row.activatedAt().toInstant(ZoneOffset.UTC), null,
                row.confirmedAt() == null ? null : row.confirmedAt().toInstant(ZoneOffset.UTC));
    }
}
