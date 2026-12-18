package com.rigour.mall.support.internal;

import static com.rigour.mall.support.api.SupportDesk.Status.*;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.support.api.SupportDesk;
import com.rigour.mall.support.internal.SupportMapper.Receipt;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class DatabaseSupportDesk implements SupportDesk {
    private static final String TIME = "(?:[01]\\d|2[0-3]):[0-5]\\d";
    private final SupportMapper mapper;
    private final IdGenerator ids;

    DatabaseSupportDesk(SupportMapper mapper, IdGenerator ids) {
        this.mapper = mapper;
        this.ids = ids;
    }

    @Override
    @Transactional(readOnly = true)
    public Page search(Filter input) {
        String agent = trim(input.agent());
        if (!agent.isEmpty() && !agent.equals("unassigned") && !agent.matches("[1-9][0-9]{0,18}"))
            throw BizException.badRequest("处理客服无效");
        String category = trim(input.category());
        if (!category.isEmpty() && !DatabaseFaqDirectory.CATEGORIES.contains(category)) throw BizException.badRequest("问题分类无效");
        return page(new Filter(trim(input.keyword()), category, agent, input.status(), input.page()), null);
    }

    @Override
    @Transactional(readOnly = true)
    public Page mine(long customerId, int page) {
        return page(new Filter("", "", "", null, page), customerId);
    }

    private Page page(Filter filter, Long owner) {
        long total = mapper.total(filter, owner);
        int page = (int) Math.max(1, Math.min(filter.page(), (total + 9) / 10));
        return new Page(mapper.search(filter, owner, 10L * (page - 1)), total, page, mapper.counts(owner),
                owner == null ? mapper.agents(null) : List.of());
    }

    @Override
    @Transactional(readOnly = true)
    public Conversation forStaff(long id) {
        return conversation(id, null);
    }

    @Override
    @Transactional(readOnly = true)
    public Conversation forCustomer(long customerId, long id) {
        return conversation(id, customerId);
    }

    private Conversation conversation(long id, Long owner) {
        var row = mapper.ticket(id, owner);
        if (row == null) throw BizException.notFound("未找到可访问的工单");
        return new Conversation(row, mapper.messages(id, owner));
    }

    @Override
    public Write submit(long customerId, Submission input, String key) {
        String category = trim(input.category());
        if (!DatabaseFaqDirectory.CATEGORIES.contains(category)) throw BizException.badRequest("请选择问题分类");
        String text = required(input.text(), "问题描述", 4000);
        String subject = trim(input.subject());
        if (subject.length() > 100) throw BizException.badRequest("问题标题最多100字");
        if (subject.isEmpty()) subject = text.substring(0, text.offsetByCodePoints(0, Math.min(36, text.codePointCount(0, text.length()))));
        String order = trim(input.orderNo());
        if (order.length() > 32) throw BizException.badRequest("订单号无效");
        var write = reserve(false, customerId, key, ids.nextId(), "submit", category, subject, text, order);
        if (write.replayed()) return write;
        var member = mapper.member(customerId, order.isEmpty() ? null : order);
        if (member == null) throw BizException.notFound("未找到可访问的用户或订单");
        mapper.insertTicket(write.id(), customerId, member, subject, category);
        mapper.append(ids.nextId(), write.id(), null, customerId, member.name(), "MESSAGE", text);
        return write;
    }

    @Override
    public Write handle(long staffId, String name, long id, StaffAction action, Change c, String key) {
        var write = reserve(true, staffId, key, id, action.name(), c.version(), c.agentId(), c.text());
        if (write.replayed()) return write;
        var state = lock(id, null, c.version());
        Status status = state.status();
        Long agent = state.agentId();
        String result = null;
        switch (action) {
            case accept -> {
                if (status != OPEN) throw BizException.stateConflict("此工单已受理，请刷新或使用分配操作");
                agent = eligible(staffId);
                status = IN_PROGRESS;
            }
            case assign -> {
                if (status == RESOLVED) throw BizException.stateConflict("已解决工单需客户重新打开后再分配");
                agent = eligible(c.agentId());
                status = IN_PROGRESS;
            }
            case note, reply, resolve -> {
                String kind = "MESSAGE";
                String text = required(c.text(), "消息", 4000);
                if (action == StaffAction.note) {
                    kind = "NOTE";
                } else if (action == StaffAction.resolve) {
                    if (status != IN_PROGRESS) throw BizException.stateConflict("仅处理中的工单可以提交处理结果");
                    kind = "RESULT";
                    result = text;
                    status = PENDING_CONFIRM;
                } else {
                    if (status == OPEN) throw BizException.stateConflict("请先接单或分配接待客服");
                    if (status == RESOLVED) throw BizException.stateConflict("工单已解决，请客户先重新打开");
                    status = IN_PROGRESS;
                }
                mapper.append(ids.nextId(), id, staffId, staffId, settings().nickname() + " · " + name, kind, text);
            }
        }
        if (mapper.update(id, state.version(), staffId, status, agent, action == StaffAction.note, result) != 1)
            throw stale();
        return write;
    }

    @Override
    public Write respond(long customerId, long id, CustomerAction action, Change c, String key) {
        var write = reserve(false, customerId, key, id, action.name(), c.version(), c.resolved(), c.text());
        if (write.replayed()) return write;
        var state = lock(id, customerId, c.version());
        Status status = state.status();
        Long agent = state.agentId();
        String text = trim(c.text());
        String kind = "MESSAGE";
        if (action == CustomerAction.message) {
            if (status == RESOLVED) throw BizException.stateConflict("工单已解决，请先重新打开");
            if (status == PENDING_CONFIRM) status = IN_PROGRESS;
        } else {
            if (action == CustomerAction.confirm) {
                if (status != PENDING_CONFIRM || c.resolved() == null)
                    throw BizException.stateConflict("请对待确认的处理结果选择已解决或未解决");
                kind = "CONFIRMATION";
                if (text.isEmpty()) text = c.resolved() ? "客户确认：问题已解决。" : "客户反馈：问题尚未解决，请继续处理。";
            } else {
                if (status != RESOLVED && status != PENDING_CONFIRM)
                    throw BizException.stateConflict("当前工单无需重新打开");
                kind = "REOPEN";
            }
            if (action == CustomerAction.confirm && Boolean.TRUE.equals(c.resolved())) {
                status = RESOLVED;
            } else if (agent != null && !mapper.agents(agent).isEmpty()) {
                status = IN_PROGRESS;
            } else {
                status = OPEN;
                agent = null;
            }
        }
        text = required(text, action == CustomerAction.reopen ? "重新打开原因" : "消息", 4000);
        var member = mapper.member(customerId, null);
        if (member == null) throw BizException.notFound("未找到可访问的用户");
        mapper.append(ids.nextId(), id, null, customerId, member.name(), kind, text);
        if (mapper.update(id, state.version(), null, status, agent, false, null) != 1) throw stale();
        return write;
    }

    private long eligible(Long agent) {
        if (agent == null || mapper.agents(agent).isEmpty())
            throw BizException.badRequest("请选择启用且有接待权限的客服账号");
        return agent;
    }

    private SupportMapper.State lock(long id, Long owner, long version) {
        var state = mapper.lock(id, owner);
        if (state == null) throw BizException.notFound("未找到可访问的工单");
        if ((owner == null ? state.version() : state.publicVersion()) != version) throw stale();
        return state;
    }

    @Override
    public Settings settings() {
        var settings = mapper.settings();
        if (settings == null) throw BizException.stateConflict("客服全局设置缺失");
        return settings;
    }

    @Override
    public Write configure(long staffId, Settings s, String key) {
        String start = trim(s.workStart()), end = trim(s.workEnd()), hotline = trim(s.hotline());
        if (!start.matches(TIME) || !end.matches(TIME) || start.equals(end)) throw BizException.badRequest("请配置有效工作时段");
        if (hotline.length() > 60 || s.online() == null) throw BizException.badRequest("热线或接待状态配置无效");
        var data = new Settings(required(s.nickname(), "客服昵称", 40), s.online(), start, end, hotline,
                required(s.welcome(), "欢迎语", 1000), required(s.responseNote(), "响应说明", 1000), s.version());
        var write = reserve(true, staffId, key, 1, "settings", data.version(), data.nickname(), data.online(),
                start, end, hotline, data.welcome(), data.responseNote());
        if (!write.replayed() && mapper.configure(staffId, data) != 1)
            throw BizException.versionConflict("客服设置已更新，请刷新后核对再保存，当前输入已保留");
        return write;
    }

    // 唯一键串行化同一身份的并发重试。事务回滚时占位也回滚，重放不再写入消息或审计。
    private Write reserve(boolean staff, long actor, String key, long target, String action, Object... values) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{1,80}")) throw BizException.badRequest("请提供有效请求标识");
        var payload = new StringBuilder(action).append('/').append(action.equals("submit") ? 0 : target);
        for (Object value : values) {
            if (value == null) payload.append("/-");
            else payload.append('/').append(value.toString().length()).append(':').append(value);
        }
        String hash;
        try {
            hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(payload.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        var request = new Receipt(ids.nextId(), staff ? "STAFF" : "CUSTOMER", actor, key, hash, target, action);
        mapper.reserve(request);
        var saved = mapper.receipt(request);
        if (saved == null || !hash.equals(saved.fingerprint())) throw BizException.stateConflict("请求标识已用于其他操作");
        return new Write(saved.targetId(), saved.id() != request.id());
    }

    private static String trim(String value) { return value == null ? "" : value.strip(); }

    private static String required(String value, String label, int max) {
        String text = trim(value);
        if (text.isEmpty() || text.length() > max) throw BizException.badRequest(label + "须为1至" + max + "字");
        return text;
    }

    private static BizException stale() {
        return BizException.versionConflict("工单已更新，请核对最新会话再操作");
    }
}
