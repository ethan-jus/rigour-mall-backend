package com.rigour.mall.catalog.api.cash;

import java.time.Instant;
import java.util.List;

/** 现金折扣的运营维护和订单销售授权查询。 */
public interface CashOrderRules {
    /** 分页查询未删除的现金折扣规则。 */
    CashOrderRulePage list(String name, Boolean enabled, int page, int size);

    /** 按规则内部编号查看尚未删除的配置。 */
    CashOrderRule find(long id);

    /** 批量读取当前有效的手动销售授权；写事务用共享锁避免规则并发变更。 */
    List<CashOrderRule> activeSalesRules(Instant now, boolean lock);

    /** 创建新规则，返回保存结果。 */
    CashOrderRule create(long actorId, CashRuleDraft draft);

    /** 保存规则，要求版本与现存配置一致。 */
    CashOrderRule update(long actorId, long id, long version, CashRuleDraft draft);

    /** 按并发版本启用或停用规则。 */
    CashOrderRule status(long actorId, long id, long version, boolean enabled);

    /** 按并发版本逻辑删除已停用规则。 */
    void delete(long actorId, long id, long version);
}
