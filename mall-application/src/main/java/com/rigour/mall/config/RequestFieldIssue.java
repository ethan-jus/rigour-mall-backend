package com.rigour.mall.config;

import com.rigour.mall.config.GlobalExceptionHandler.FieldViolation;
import com.rigour.mall.foundation.ErrorCode;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import tools.jackson.core.JacksonException;

/** 将框架参数错误转为可直接展示的提示。只取字段路径，不输出原始输入、堆栈或校验正则。 */
final class RequestFieldIssue {
    private RequestFieldIssue() {}

    static FieldViolation describe(Exception ex) {
        return switch (ex) {
            case MissingRequestHeaderException header -> issue(header.getHeaderName(),
                    "Idempotency-Key".equalsIgnoreCase(header.getHeaderName())
                            ? "缺少提交凭证，请刷新页面后重新提交" : "缺少必要的请求信息，请刷新后重试");
            case MissingServletRequestPartException part -> issue(part.getRequestPartName(),
                    "file".equals(part.getRequestPartName()) ? "请选择要上传的文件" : label(part.getRequestPartName()) + "不能为空");
            case MissingServletRequestParameterException param -> required(param.getParameterName());
            case MethodArgumentTypeMismatchException param -> invalid(param.getName());
            case HandlerMethodValidationException validation when !validation.getParameterValidationResults().isEmpty() -> {
                var result = validation.getParameterValidationResults().getFirst();
                var field = result.getMethodParameter().getParameterName();
                var errors = result.getResolvableErrors();
                yield field == null ? null : issue(field, detail(field, errors.isEmpty() ? null : errors.getFirst().getDefaultMessage()));
            }
            default -> ex.getCause() instanceof JacksonException json ? jsonField(json) : null;
        };
    }

    private static FieldViolation jsonField(JacksonException json) {
        StringBuilder field = new StringBuilder();
        for (var ref : json.getPath()) {
            if (ref.getIndex() >= 0) {
                field.append('[').append(ref.getIndex()).append(']');
            } else {
                String key = ref.getPropertyName();
                if (key == null || !key.matches("[A-Za-z][A-Za-z0-9_]{0,63}")) return null;
                if (!field.isEmpty()) field.append('.');
                field.append(key);
            }
            if (field.length() > 128) return null;
        }
        return field.isEmpty() ? null : invalid(field.toString());
    }

    private static FieldViolation issue(String field, String message) {
        return new FieldViolation(field, ErrorCode.INVALID_PARAMETER.name(), message);
    }

    private static FieldViolation invalid(String field) {
        if (field.equals("quantity") || field.endsWith(".quantity")) return issue(field, "数量必须为整数，请核对后重试");
        return issue(field, label(field) + "格式不正确，请核对后重试");
    }

    private static FieldViolation required(String field) {
        return issue(field, label(field) + "不能为空");
    }

    static String detail(String field, String message) {
        String name = label(field);
        if (message == null || message.isBlank() || message.contains("正则") || message.contains("匹配")
                || message.chars().noneMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN)) {
            return name + "填写有误，请检查格式和取值范围";
        }
        String text = message.startsWith("不能为空") || message.startsWith("不能为null") || message.startsWith("必须")
                || message.startsWith("最小") || message.startsWith("最大") ? name + message : message;
        if (field.startsWith("condition.")) return "条件商品的" + text;
        if (field.startsWith("gift.")) return "赠品的" + text;
        return text;
    }

    private static String label(String path) {
        String field = path.substring(path.lastIndexOf('.') + 1);
        return switch (field) {
            case "page" -> "页码";
            case "size" -> "每页条数";
            case "status" -> "状态";
            case "orderDate" -> "下单日期";
            case "paymentStatus" -> "支付状态";
            case "displayStatus" -> "订单状态";
            case "payMode", "settlementMode" -> "支付或结算方式";
            case "addressId" -> "收货地址";
            case "clubId" -> "俱乐部";
            case "termCode" -> "账期档位";
            case "quoteToken" -> "预结算凭证";
            case "approvalToken" -> "负责人验证凭证";
            case "orderNo", "orderNos" -> "订单编号";
            case "transactionNo" -> "交易流水号";
            case "amount" -> "金额";
            case "invoiceType" -> "发票类型";
            case "businessType" -> "业务类型";
            case "issuedAt" -> "开票日期";
            case "itemId" -> "商品明细编号";
            case "items" -> "明细列表";
            case "offerId", "saleProductNo" -> "在售商品编号";
            case "productCode" -> "商品编号";
            case "skuCode" -> "商品规格编码";
            case "saleUnitMode" -> "售卖方式";
            case "quantity" -> "数量";
            case "boxQty" -> "每售卖单位件数";
            case "casePackQty" -> "整箱数量";
            case "files" -> "商品图片";
            case "importMode" -> "导入方式";
            case "duplicateStrategy" -> "重复数据处理方式";
            case "sort" -> "排序方式";
            case "unitMode" -> "数量单位";
            case "imageFileKeys" -> "商品图片";
            case "file", "fileKeys" -> "上传文件";
            case "description" -> "商品描述";
            case "version", "versionId", "versionNo" -> "版本号";
            case "templateCode" -> "合同模板编号";
            case "content" -> "合同正文";
            case "ruleName", "name" -> "名称";
            case "discountRateBps" -> "折扣";
            case "condition" -> "促销条件";
            case "gift" -> "赠品";
            case "minOrderAmount" -> "订单金额门槛";
            case "validFrom", "validTo" -> "生效时间";
            case "cityCodes", "provinceCodes" -> "生效地区";
            case "enabled", "active" -> "启用状态";
            case "promotionSelectionIds" -> "赠品规则";
            case "buyerNote" -> "买家备注";
            case "action" -> "操作类型";
            case "reason" -> "操作说明";
            case "ruleId", "ruleCode" -> "规则编号";
            case "rateBps" -> "销售折扣";
            case "salesMinRateBps" -> "最低折扣";
            case "salesMaxRateBps" -> "最高折扣";
            case "orderStatus" -> "订单状态";
            case "paymentStage" -> "支付阶段";
            case "collectionGroup" -> "收款分组";
            case "selected" -> "勾选状态";
            default -> "请求参数";
        };
    }
}
