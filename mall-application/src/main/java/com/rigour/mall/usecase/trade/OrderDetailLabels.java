package com.rigour.mall.usecase.trade;

import java.util.Map;

/**
 * 订单详情当次读取的公共字典，兼容历史流程编码。
 * @param groups 按字典编码和业务编码分组的展示名称
 */
record OrderDetailLabels(Map<String, Map<String, String>> groups) {
    String label(String group, String code) {
        return code == null ? null : groups.getOrDefault(group, Map.of()).getOrDefault(code, code);
    }

    String event(String code) {
        return label("trade_order_event", code);
    }

    /** 归一为交易内部流程节点，避免把内部待签约误作履约待签收。 */
    static String workflowCode(String status) {
        return switch (status) {
            case "PENDING_PAYMENT" -> "PENDING_PAY";
            case "PENDING_AUTHORIZATION" -> "PENDING_SIGN";
            case "PENDING_OUTBOUND" -> "TO_SHIP";
            case "PARTIAL_OUTBOUND" -> "PARTIAL_SHIPPED";
            case "CANCELED" -> "CANCELLED";
            default -> status;
        };
    }

    String status(String status) {
        return switch (workflowCode(status)) {
            case "PENDING_PAY" -> label("trade_order_payment_status", "UNPAID");
            case "PENDING_SIGN" -> event("PENDING_AUTHORIZATION");
            case "TO_SHIP" -> label("trade_order_status", "PENDING_OUTBOUND");
            case "PARTIAL_SHIPPED" -> label("trade_order_status", "PARTIAL_OUTBOUND");
            case "SHIPPED" -> label("trade_order_status", "PENDING_SIGN");
            case "COMPLETED" -> label("trade_order_status", "COMPLETED");
            case "CANCELLED" -> label("trade_order_payment_status", "CANCELED");
            case "CLOSED" -> event("CLOSED");
            default -> status;
        };
    }
}
