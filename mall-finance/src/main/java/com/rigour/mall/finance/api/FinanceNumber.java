package com.rigour.mall.finance.api;

import com.rigour.mall.foundation.BizException;

/** 仅用于商城新建的内部单号，不处理票面号码、银行流水或已有单据的关联编号。 */
public enum FinanceNumber {
    RECEIVABLE("AR", "应收单"),
    RECEIPT("RCPT", "收款单"),
    SUPPLIER_PAYMENT("PMT", "供应商付款单"),
    INVOICE_REQUEST("KP", "开票申请"),
    INVOICE("FP", "发票内部");

    private final String prefix;
    private final String label;

    FinanceNumber(String prefix, String label) {
        this.prefix = prefix;
        this.label = label;
    }

    /**
     * 生成新单号。应收、收款、付款传本行主键，申请与进销项发票传独立分配的雪花 ID。
     *
     * @param id 服务端分配的正数雪花 ID。
     * @return 业务前缀加不补零的十进制编号。
     * @throws BizException 分配的 ID 无效。
     */
    public String generate(long id) {
        if (id <= 0) {
            throw invalid();
        }
        return prefix + id;
    }

    /**
     * 校验从应用层接收的新单号，回拼比较可排除前导零、正号及非 ASCII 数字。
     *
     * @param number 尚未入库的新单号。
     * @throws BizException 编号不符合当前单据格式或超出正数雪花 ID 范围。
     */
    public void requireGenerated(String number) {
        if (number == null || !number.startsWith(prefix)) {
            throw invalid();
        }
        try {
            long id = Long.parseLong(number, prefix.length(), number.length(), 10);
            if (!generate(id).equals(number)) {
                throw invalid();
            }
        } catch (NumberFormatException ex) {
            throw invalid();
        }
    }

    private BizException invalid() {
        return BizException.stateConflict(label + "编号无效，未保存单据");
    }
}
