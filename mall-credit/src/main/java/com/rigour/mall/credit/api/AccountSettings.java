package com.rigour.mall.credit.api;

import java.math.BigDecimal;
import java.util.List;

/**
 * @param version 两个页签共享的并发版本
 * @param cashDiscount 现金参考折数（只读）
 * @param accountLimit 单俱乐部默认额度，元（只读）
 * @param remindDays 到期前提醒天数（只读）
 * @param defaultTermCode 首选支付档位
 * @param modes 当前档位，不含退役档
 * @param risk 独立内部风控参数
 */
public record AccountSettings(long version, BigDecimal cashDiscount, BigDecimal accountLimit, int remindDays,
                              String defaultTermCode, List<Mode> modes, Risk risk) {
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
