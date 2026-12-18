package com.rigour.mall.support.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.support.api.FaqDirectory;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseFaqDirectory implements FaqDirectory {
    static final Set<String> CATEGORIES =
            Set.of("订单与支付", "物流与发货", "售后问题", "发票问题", "俱乐部等级", "其他问题");
    private final FaqMapper mapper;
    private final IdGenerator idGenerator;

    DatabaseFaqDirectory(FaqMapper mapper, IdGenerator idGenerator) {
        this.mapper = mapper;
        this.idGenerator = idGenerator;
    }

    @Override
    public List<Faq> forStaff() {
        return mapper.selectForStaff().stream().map(DatabaseFaqDirectory::view).toList();
    }

    @Override
    public List<PublishedFaq> published(boolean shortcutOnly) {
        return mapper.selectPublished(shortcutOnly).stream()
                .map(row -> new PublishedFaq(row.question(), row.answer(), row.category()))
                .toList();
    }

    @Override
    @Transactional
    public Faq create(Draft draft, long operatorId) {
        var row = toRow(idGenerator.nextId(), draft, 0, 1);
        if (row.enabled() && draft.shortcut()) checkLimit(row, lockLimit());
        mapper.insertQuestion(row, operatorId);
        return view(row);
    }

    @Override
    @Transactional
    public Faq edit(long id, long version, Draft draft, boolean mayChangeVisibility, long operatorId) {
        int limit = draft.enabled() && draft.shortcut() ? lockLimit() : 0;
        var existing = current(id, version);
        if (!mayChangeVisibility && existing.enabled() != draft.enabled()) {
            throw BizException.forbidden("没有启停常见问题的权限");
        }
        var row = toRow(id, draft, existing.sortOrder(), version);
        checkLimit(row, limit);
        update(row, operatorId);
        return new Faq(id, row.question(), row.answer(), row.category(), row.enabled(), draft.shortcut(), version + 1);
    }

    @Override
    @Transactional
    public void setEnabled(long id, long version, boolean enabled, long operatorId) {
        int limit = enabled ? lockLimit() : 0;
        var old = current(id, version);
        var row = new FaqRow(id, old.faqType(), old.category(), old.question(), old.answer(),
                old.sortOrder(), enabled, false, version);
        checkLimit(row, limit);
        update(row, operatorId);
    }

    @Override
    @Transactional
    public void delete(long id, long version, long operatorId) {
        if (mapper.deleteQuestion(id, version, operatorId) != 1) throw stale();
    }

    // 先锁全局设置行，再读取快捷问题。即使列表为空，并发新增与重新启用也共用同一个上限。
    private int lockLimit() {
        Integer limit = mapper.lockShortcutLimit();
        if (limit == null) throw BizException.stateConflict("客服全局设置缺失");
        return Math.min(3, limit);
    }

    private void checkLimit(FaqRow row, int limit) {
        if (row.enabled() && "QUICK".equals(row.faqType())
                && mapper.activeShortcutIds().stream().filter(id -> !id.equals(row.id())).count() >= limit) {
            throw BizException.stateConflict("最多设置" + limit + "条启用快捷问题，请先关闭另一条快捷");
        }
    }

    private static FaqRow toRow(long id, Draft draft, int order, long version) {
        if (!CATEGORIES.contains(draft.category())) throw BizException.badRequest("请选择有效问题类型");
        String q = draft.question().strip();
        String a = draft.answer().strip();
        if (q.isEmpty() || q.length() > 200) throw BizException.badRequest("问题须为1至200字");
        if (a.isEmpty() || a.length() > 6000) throw BizException.badRequest("答案须为1至6000字");
        return new FaqRow(id, draft.shortcut() ? "QUICK" : "NORMAL", draft.category(),
                q, a, order, draft.enabled(), false, version);
    }

    private FaqRow current(long id, long version) {
        var row = mapper.lockQuestion(id);
        if (row == null || row.version() != version) throw stale();
        return row;
    }

    private void update(FaqRow row, long operatorId) {
        if (mapper.updateQuestion(row, operatorId) != 1) throw stale();
    }

    private static BizException stale() {
        return BizException.stateConflict("问题已更新或移除，请刷新后再操作");
    }

    private static Faq view(FaqRow row) {
        return new Faq(row.id(), row.question(), row.answer(), row.category(), row.enabled(),
                "QUICK".equals(row.faqType()), row.version());
    }
}
