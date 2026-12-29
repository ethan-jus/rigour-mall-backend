package com.rigour.mall.contract.api;

import com.rigour.mall.foundation.BusinessError;
import com.rigour.mall.foundation.ErrorCode;

/** 合同业务异常。已对外发布的编号不可随枚举排序变化或重复使用。 */
public enum ContractError implements BusinessError {
    CONTRACT_NUMBER_INVALID("74000001", ErrorCode.STATE_CONFLICT, "合同编号无效，请重新确认订单"),
    TEMPLATE_CREATE_FAILED("74000002", ErrorCode.STATE_CONFLICT, "合同模板创建失败，请刷新后重试"),
    TEMPLATE_NOT_FOUND("74000003", ErrorCode.NOT_FOUND, "合同模板不存在"),
    TEMPLATE_VERSION_NOT_FOUND("74000004", ErrorCode.NOT_FOUND, "未找到该模板的合同版本"),
    TEMPLATE_UNCHANGED("74000005", ErrorCode.STATE_CONFLICT, "合同乙方、正文和电子章均无变化，请核对已有版本"),
    DRAFT_SAVE_FAILED("74000006", ErrorCode.STATE_CONFLICT, "合同待生效版本保存失败，请刷新后重试"),
    SEAL_IMAGE_INVALID("74000007", ErrorCode.INVALID_PARAMETER, "只能上传一张 PNG 电子章"),
    TEMPLATE_UNCONFIRMED("74000008", ErrorCode.STATE_CONFLICT, "请先确认当前模板的待生效版本"),
    ORDER_CONTRACT_MISSING("74000009", ErrorCode.NOT_FOUND, "当前订单尚未关联合同"),
    TEMPLATE_STALE("74000010", ErrorCode.VERSION_CONFLICT, "模板不存在或已被修改，请刷新后确认"),
    TEMPLATE_LENGTH_INVALID("74000011", ErrorCode.INVALID_PARAMETER, "请填写 1 至 50000 字的合同正文"),
    TEMPLATE_VARIABLE_UNKNOWN("74000012", ErrorCode.INVALID_PARAMETER, "合同正文含不支持的变量，请从可用变量中重新选择"),
    TEMPLATE_VARIABLE_INVALID("74000013", ErrorCode.INVALID_PARAMETER, "合同变量格式错误，请使用成对的双花括号"),
    SIGN_RECEIPT_MISMATCH("74000014", ErrorCode.STATE_CONFLICT, "签署回执与本次合同不一致，请重新确认订单"),
    SIGN_AUTHORIZATION_EXPIRED("74000015", ErrorCode.STATE_CONFLICT, "签约授权或合同版本已失效，请重新确认订单"),
    CONTRACT_ORDER_MISMATCH("74000016", ErrorCode.STATE_CONFLICT, "合同编号与销售订单不匹配，请重新确认订单"),
    CONTRACT_PARTIES_MISSING("74000017", ErrorCode.STATE_CONFLICT, "缺少签约俱乐部或合同模板编号，请重新确认订单"),
    AUTHORITY_INVALID("74000018", ErrorCode.INVALID_PARAMETER, "请核对签约双方、授权凭证及有效期"),
    AUTHORITY_SUBJECT_MISMATCH("74000019", ErrorCode.STATE_CONFLICT, "签署人与俱乐部的有效账期采购资格不匹配"),
    AUTHORITY_CONFLICT("74000020", ErrorCode.STATE_CONFLICT, "已有签约授权与本次凭据不符或已失效，请重新核实"),
    TEMPLATE_SELLER_INVALID("74000021", ErrorCode.INVALID_PARAMETER, "请填写 1 至 200 个字符的乙方名称，不可换行或包含控制字符");

    private final String number;
    private final ErrorCode code;
    private final String detail;

    ContractError(String number, ErrorCode code, String detail) {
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
}
