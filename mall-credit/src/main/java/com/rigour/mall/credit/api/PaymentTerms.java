package com.rigour.mall.credit.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/** 商城支付方式、信用账期和内部风控管理。 */
public interface PaymentTerms {
    /** 批量取已退役模板，拒绝再确认和生效。 */
    Set<String> readOnlyTemplateCodes();
    /** 查询全局支付配置。 */
    AccountSettings read();
    /** 整组保存档位，返回本次新增的模板绑定。 */
    List<AccountSettings.Mode> save(Change change, long actor);
    /** 风控按版本单独保存，不能修改支付方式、到期日和授信。 */
    void saveRisk(RiskChange change, long actor);
    /** 下单时锁定现金开关，普通查询不加锁。 */
    boolean cashEnabled(boolean lock);
    /** 报价及提醒使用同一份配置，落单时共享锁定至事务提交。 */
    CheckoutPolicy checkoutPolicy(boolean lock);

    /** @param cashRate 基础现金支付倍率，关闭时为 1
     * @param accountLimit 新开授信账户的默认上限，元
     * @param remindDays 到期前提醒天数 */
    record CheckoutPolicy(BigDecimal cashRate, BigDecimal accountLimit, int remindDays) {}

    /** 查询当前默认编号。 */
    String defaultCode();

    /** @param version 当前主记录版本
     * @param modes 保留和新增的全部模式，移除的信用档位永久退役
     * @param cashDiscountEnabled 基础现金折扣开关，四项配置须一并提交或全部省略
     * @param cashDiscount 基础现金折数，新增或调整为 1 至 10，步长 0.1，原样保留历史值时例外
     * @param accountLimit 默认新开额度，元，最多两位小数
     * @param remindDays 提前提醒自然日，0 至 30 的整数，0 表示到期当天 */
    record Change(Long version, List<Draft> modes, Boolean cashDiscountEnabled, BigDecimal cashDiscount,
                  BigDecimal accountLimit, BigDecimal remindDays) {}

    /** @param termCode 已保存的业务编码，新项省略
     * @param name 名称
     * @param days 自然日数
     * @param enabled 是否启用
     * @param preferred 是否默认 */
    record Draft(String termCode, String name, Integer days, Boolean enabled, Boolean preferred) {}

    /** @param version 当前主记录版本
     * @param basis 风控时间依据，OVERDUE 逾期或 AGING 账龄
     * @param basisConfirmed 是否已确认该口径
     * @param stageOneDays 跟进阈值
     * @param stageTwoDays 管控阈值 */
    record RiskChange(Long version, String basis, Boolean basisConfirmed, Integer stageOneDays, Integer stageTwoDays) {}
}
