package com.rigour.mall.credit.api;

import com.rigour.mall.foundation.BusinessError;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;

/** 账期与授信业务异常。已对外发布的编号不可随枚举排序变化或重复使用。 */
public enum CreditError implements BusinessError {
    PAYMENT_SETTINGS_MISSING("75000001", ErrorCode.STATE_CONFLICT, "未找到有效的订单支付设置，请联系管理员"),
    RISK_VERSION_REQUIRED("75000002", ErrorCode.INVALID_PARAMETER, "缺少风控设置版本号，请刷新后重试"),
    RISK_BASIS_REQUIRED("75000003", ErrorCode.INVALID_PARAMETER, "请选择按逾期天数或账龄计算风险"),
    RISK_CONFIRMATION_REQUIRED("75000004", ErrorCode.INVALID_PARAMETER, "请指定是否已确认风控口径"),
    RISK_FIRST_DAYS_INVALID("75000005", ErrorCode.INVALID_PARAMETER, "第一阶段天数须在 1 至 88 天之间"),
    RISK_SECOND_DAYS_INVALID("75000006", ErrorCode.INVALID_PARAMETER, "第二阶段天数须大于第一阶段且小于 90 天"),
    TERMS_VERSION_REQUIRED("75000007", ErrorCode.INVALID_PARAMETER, "缺少账期设置版本号，请刷新后重试"),
    TERM_COUNT_INVALID("75000008", ErrorCode.INVALID_PARAMETER, "请保留现金、货到付款，并最多设置 30 个信用账期"),
    TERM_REQUIRED("75000009", ErrorCode.INVALID_PARAMETER, "%s不能为空"),
    TERM_NAME_INVALID("75000010", ErrorCode.INVALID_PARAMETER, "%s的名称须为 1 至 30 个字符"),
    TERM_ENABLED_REQUIRED("75000011", ErrorCode.INVALID_PARAMETER, "%s须选择启用状态"),
    TERM_DEFAULT_REQUIRED("75000012", ErrorCode.INVALID_PARAMETER, "%s须指定是否默认"),
    TERM_DAYS_REQUIRED("75000013", ErrorCode.INVALID_PARAMETER, "%s须填写账期天数"),
    CASH_DAYS_INVALID("75000014", ErrorCode.INVALID_PARAMETER, "%s为现金支付，天数固定为 0"),
    TERM_DAYS_INVALID("75000015", ErrorCode.INVALID_PARAMETER, "%s的账期须在 1 至 30 天之间"),
    TERM_DAYS_REPEATED("75000016", ErrorCode.INVALID_PARAMETER, "%s的天数与其他档位重复，请核对"),
    TERM_CODE_INVALID("75000017", ErrorCode.INVALID_PARAMETER, "%s不存在、已移除或重复，请刷新后核对"),
    TERM_NAME_FROZEN("75000018", ErrorCode.INVALID_PARAMETER, "%s已保存，不能直接修改名称"),
    TERM_DAYS_FROZEN("75000019", ErrorCode.INVALID_PARAMETER, "%s已保存，要修改天数请移除后重新新增信用账期"),
    DEFAULT_TERM_INVALID("75000020", ErrorCode.INVALID_PARAMETER, "只能选择一个已启用的默认支付方式"),
    DEFAULT_TERM_REQUIRED("75000021", ErrorCode.INVALID_PARAMETER, "请选择启用中的默认支付方式"),
    BASIC_TERM_REQUIRED("75000022", ErrorCode.INVALID_PARAMETER, "现金和货到付款为基础支付方式，不能删除"),
    DISCOUNT_SWITCH_REQUIRED("75000023", ErrorCode.INVALID_PARAMETER, "请选择是否启用基础现金折扣"),
    CASH_DISCOUNT_INVALID("75000024", ErrorCode.INVALID_PARAMETER, "基础现金折扣须为 1 至 10 折，按 0.1 折递增"),
    REMINDER_DAYS_INVALID("75000025", ErrorCode.INVALID_PARAMETER, "到期提醒须为 0 至 30 的整数天数"),
    CREDIT_LIMIT_INVALID("75000026", ErrorCode.INVALID_PARAMETER, "授信额度须为非负金额，最多16位整数和两位小数"),
    SETTINGS_STALE("75000027", ErrorCode.STATE_CONFLICT, "支付与风控设置已更新，请重新打开后再操作"),
    CREDIT_ORDER_INVALID("75000031", ErrorCode.STATE_CONFLICT, "授信预占的销售订单编号无效，请重新确认订单"),
    CREDIT_ACCOUNT_INCOMPLETE("75000032", ErrorCode.STATE_CONFLICT, "授信账户、账期档位或合同模板缺失，请重新确认订单"),
    RESERVATION_AMOUNT_INVALID("75000033", ErrorCode.INVALID_PARAMETER, "账期订单的额度预占金额必须大于零"),
    CREDIT_UNAVAILABLE("75000034", ErrorCode.STATE_CONFLICT, "俱乐部额度不足或账期账户已停用，请更换支付方式或联系管理员"),
    GRANT_PARTIES_INVALID("75000041", ErrorCode.INVALID_PARAMETER, "请核实授信俱乐部编号和审批人员"),
    GRANT_ALREADY_EXISTS("75000042", ErrorCode.STATE_CONFLICT, "授信账户已存在或开户记录冲突，请核对原账户"),
    REPAYMENT_MISMATCH("75000051", ErrorCode.STATE_CONFLICT, "原订单、授信占额或账户余额不一致，已取消本次收款，请核对授信流水"),
    CREDIT_RETURN_INVALID("75000061", ErrorCode.INVALID_PARAMETER, "请核对退货订单号、售后单号和实际冲减额"),
    CREDIT_RETURN_MISMATCH("75000062", ErrorCode.STATE_CONFLICT, "订单授信明细、账户或退货流水不一致，请核对原单占额及已退金额");

    private final String number;
    private final ErrorCode code;
    private final String detail;

    CreditError(String number, ErrorCode code, String detail) {
        this.number = number;
        this.code = code;
        this.detail = detail;
    }

    @Override
    public String number() {
        return number;
    }

    @Override
    public ErrorCode code() {
        return code;
    }

    @Override
    public String detail() {
        return detail;
    }

    /** 使用服务端生成的档位序号定位表单行，不回显表单数据。 */
    public BizException row(String field, String row) {
        return field(field, detail.formatted(row));
    }
}
