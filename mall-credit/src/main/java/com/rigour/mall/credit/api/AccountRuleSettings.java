package com.rigour.mall.credit.api;

/** 账期规则主档及预警档位统一读写。 */
public interface AccountRuleSettings {
    /** 按同一时间点读取两类账期及分档，配置不完整时拒绝生成错误预警。 */
    AccountSettings read();

    /** 先校验整套规则，再以全局版本为并发边界原子保存；过期版本返回冲突。 */
    AccountSettings save(AccountSettings settings, long actorId);
}
