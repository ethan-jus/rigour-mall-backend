package com.rigour.mall.usecase.trade.checkout;

/** 提交结果及 HTTP 状态判定，重放标识不暴露到业务响应。 */
public record CheckoutResult(
        /** 初始建单结果。 */
        SubmittedOrder order,
        /** 是否为同一次提交的重试。 */
        boolean replayed) {}
