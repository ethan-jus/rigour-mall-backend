package com.rigour.mall.credit.api;

import java.math.BigDecimal;
import java.util.List;

/**
 * @param version 两个页签共享的并发版本
 * @param cashDiscountEnabled 是否参与现金自动择优
 * @param cashDiscount 当前生效的基础现金折数，未启用时返回 10（无基础优惠）
 * @param accountLimit 单俱乐部默认额度，元
 * @param remindDays 到期前提醒天数
 * @param defaultTermCode 首选支付档位
 * @param modes 当前档位，不含退役档
 * @param risk 独立内部风控参数
 * @param contractReadyTerms 具备生效合同的支付档位编号，仅管理端账期配置查询使用。
 */
public record AccountSettings(long version, boolean cashDiscountEnabled, BigDecimal cashDiscount, BigDecimal accountLimit, int remindDays,
                              String defaultTermCode, List<Mode> modes, Risk risk, List<String> contractReadyTerms) {
    /** 模块内部读取不包含合同域资料，由配置用例批量核验。 */
    public AccountSettings(long version, boolean cashDiscountEnabled, BigDecimal cashDiscount, BigDecimal accountLimit,
                           int remindDays, String defaultTermCode, List<Mode> modes, Risk risk) {
        this(version, cashDiscountEnabled, cashDiscount, accountLimit, remindDays, defaultTermCode, modes, risk, List.of());
    }

    /** @param termCode 唯一业务编号
     * @param name 档位名称
     * @param days 账期天数
     * @param enabled 启用标记
     * @param templateCode 绑定的合同模板，现金无合同 */
    public record Mode(String termCode, String name, int days, boolean enabled, String templateCode) {}

    /** @param basis OVERDUE 逾期或 AGING 账龄
     * @param basisConfirmed 风控口径已确认标志
     * @param stageOneDays 第一阶段跟进天数
     * @param stageTwoDays 第二阶段管控天数 */
    public record Risk(String basis, boolean basisConfirmed, int stageOneDays, int stageTwoDays) {}
}
