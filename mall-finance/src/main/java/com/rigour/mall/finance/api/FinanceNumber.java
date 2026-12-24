package com.rigour.mall.finance.api;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PrefixedId;

/** 仅用于商城新建的内部单号，不处理票面号码、银行流水或已有单据的关联编号。 */
public enum FinanceNumber {
    RECEIVABLE("AR", "应收单"),
    RECEIPT("SK", "收款单"),
    SUPPLIER_PAYABLE("AP", "供应商应付单"),
    SUPPLIER_PAYMENT("FK", "供应商付款单"),
    INVOICE_REQUEST("KP", "开票申请"),
    INVOICE("FP", "发票内部");

    private final PrefixedId number;
    private final String label;

    FinanceNumber(String prefix, String label) {
        this.number = new PrefixedId(prefix);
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
        return number.format(id);
    }

    /**
     * 校验从应用层接收的新单号，回拼比较可排除前导零、正号及非 ASCII 数字。
     *
     * @param number 尚未入库的新单号。
     * @throws BizException 编号不符合当前单据格式或超出正数雪花 ID 范围。
     */
    public void requireGenerated(String number) {
        if (this.number.parse(number).isEmpty()) {
            throw invalid();
        }
    }

    /** 收付款使用本单主键，不能混入其他单据对应的有效流水。 */
    public void requireBound(Long id, String value) {
        if (id == null || !number.matches(value, id)) {
            throw invalid();
        }
    }

    private static final PrefixedId ORDER = new PrefixedId("DD");

    /** 仅校验新增应收和发票分摊对销售订单号的引用，不推导历史应收号。 */
    public static boolean validOrder(String orderNo) {
        return ORDER.parse(orderNo).isPresent();
    }

    /** 渠道交易号或银行流水源自实际凭证，保留原文，不使用内部单号的前缀规则。 */
    public static boolean validExternalSerial(String serial) {
        return serial != null && !serial.isEmpty() && serial.length() <= 128
                && serial.codePoints().noneMatch(c -> Character.isWhitespace(c)
                        || Character.isSpaceChar(c) || Character.isISOControl(c));
    }

    private BizException invalid() {
        return FinanceError.DOCUMENT_NUMBER_INVALID.exception(FinanceError.DOCUMENT_NUMBER_INVALID.detail().formatted(label));
    }
}
