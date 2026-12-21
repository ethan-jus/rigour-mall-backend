package com.rigour.mall.contract.api;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PrefixedId;

/** 新建合同的预览、签署和归档共用订单预分配的主键，合同表自身主键另行分配。 */
public final class ContractNumber {
    private static final PrefixedId CONTRACT = new PrefixedId("HT");

    private ContractNumber() {}

    /**
     * 用订单主键生成本次签约的唯一合同编号。
     *
     * @param orderId 预结算时保留的销售订单正数雪花主键。
     * @return HT 加订单主键十进制原值。
     * @throws IllegalArgumentException 订单主键非正数。
     */
    public static String fromOrderId(long orderId) {
        if (orderId <= 0) throw new IllegalArgumentException("合同需要正数销售订单 ID");
        return CONTRACT.format(orderId);
    }

    /**
     * 仅解析新签约流程生成的编号，历史合同按已保存的编号查询。
     *
     * @param contractNo 本次签约使用的合同编号。
     * @return 对应销售订单主键。
     * @throws BizException 编号格式不规范或超出正数主键范围。
     */
    public static long orderId(String contractNo) {
        return CONTRACT.parse(contractNo).orElseThrow(ContractNumber::invalid);
    }

    private static BizException invalid() {
        return ContractError.CONTRACT_NUMBER_INVALID.exception();
    }
}
