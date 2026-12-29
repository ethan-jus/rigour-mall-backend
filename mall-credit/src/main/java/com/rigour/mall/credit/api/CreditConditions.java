package com.rigour.mall.credit.api;

import java.math.BigDecimal;

/**
 * 账期结算时能够使用的一组实际额度与政策配置。
 *
 * @param accountId 已有额度记录内部 ID。0 只代表首次签约前按默认额度试算。
 * @param clubCode 唯一定位原授信账户的俱乐部编码。
 * @param termCode 当前启用的账期档位业务编码。
 * @param termName 显示给下单人的账期档位名称。
 * @param days 当前档位的自然日账期天数。
 * @param termVersion 当前档位的并发版本，用于复核报价。
 * @param templateCode 该档位绑定的合同模板业务编码。
 * @param creditLimit 俱乐部当前总额度或首次签约前的默认上限，人民币元。
 * @param usedAmount 同一账户已占用的金额，不含冻结。
 * @param frozenAmount 同一账户被冻结、不能使用的金额。
 * @param availableAmount 授信额度减去占用及冻结的可用金额，人民币元。
 */
public record CreditConditions(long accountId, String clubCode, String termCode, String termName, int days, long termVersion,
                               String templateCode, BigDecimal availableAmount, BigDecimal creditLimit,
                               BigDecimal usedAmount, BigDecimal frozenAmount) {
    public boolean firstUse() {
        return accountId == 0;
    }
}
