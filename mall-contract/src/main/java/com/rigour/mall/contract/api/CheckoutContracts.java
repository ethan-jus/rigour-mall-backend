package com.rigour.mall.contract.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 供下单用例核验当前合同模板并创建待签合同。 */
public interface CheckoutContracts {
    /**
     * 读取模板编码下当前生效的最新版本。
     *
     * @param templateCode 账期档位配置的模板业务编码。
     * @param lock 下单时在外层事务内持共享锁，普通预结算为 false。
     * @return 仍可使用的模板版本，未配置或未生效时为空。
     */
    ContractTemplate active(String templateCode, boolean lock);

    /**
     * 在创建订单的同一事务内冻结一份待签约合同。
     *
     * @param template 下单复核锁定的模板编码、业务版本和内部主键。
     * @param orderId 本次销售单内部 ID。
     * @param orderNo 对应销售订单业务编号。
     * @param contractNo 应用分配的唯一合同业务编号。
     * @param clubId 采购俱乐部 ID。
     * @param clubCode 采购俱乐部业务编号。
     * @param amount 本单应付合同金额，人民币元。
     * @param days 采用的自然日账期天数。
     * @param dueDate 从下单日起按商城业务日历确定的到期日期。
     */
    void createPending(ContractTemplate template, long orderId, String orderNo, String contractNo, long clubId,
                       String clubCode, BigDecimal amount, int days, LocalDate dueDate);
}
