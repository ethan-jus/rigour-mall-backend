package com.rigour.mall.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

@ExtendWith(OutputCaptureExtension.class)
class OrderRequestLogFilterTest {
    private static final String MINI = "/api/mini/v1/trade/orders/";

    @Test
    void distinguishesPrepaymentAndCancellationFromReadOnlyDetail(CapturedOutput out) throws Exception {
        trace("POST", MINI + "DD123/payments", 409);
        trace("POST", MINI + "DD123/cancel", 204);
        trace("GET", MINI + "credit-summary", 200);
        trace("PUT", "/api/admin/v1/credit/account-rules", 200);
        trace("GET", "/api/admin/v1/credit/account-rules", 200);
        assertThat(out.getOut()).contains("operation=发起微信预支付", "operation=取消现金订单", "orderNo=DD123",
                        "operation=查询会员账期汇总", "httpStatus=409", "httpStatus=204")
                .contains("operation=查询支付与账期", "operation=保存支付与账期")
                .doesNotContain("operation=订单详情", "取消未支付订单");
    }

    @Test
    void tracesRefundRetryWithoutRecordingKeysOrUnverifiedPathText(CapturedOutput out) throws Exception {
        trace("POST", "/api/admin/v1/orders/DD123/refunds/TK456/retries", 200);
        trace("POST", "/api/admin/v1/orders/not-an-order/refunds/not-a-refund/retries", 400);
        trace("POST", MINI + "personal-data/payments", 400);
        trace("POST", "/api/admin/v1/orders/DD00001/refunds/TK9223372036854775808/retries", 400);
        assertThat(out.getOut()).contains("operation=重试失败退款", "orderNo=DD123", "refundNo=TK456")
                .doesNotContain("DD00001", "TK9223372036854775808")
                .doesNotContain("not-an-order", "not-a-refund", "personal-data", "secret-key", "secret-query");
    }

    private static void trace(String method, String path, int status) throws Exception {
        var request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        request.addHeader("Idempotency-Key", "secret-key");
        request.addParameter("keyword", "secret-query");
        var response = new MockHttpServletResponse();
        new OrderRequestLogFilter().doFilter(request, response, (req, res) -> {
            String trace = response.getHeader("X-Trace-Id");
            assertThat(trace).isNotBlank();
            assertThat(UUID.fromString(trace).toString()).isEqualTo(MDC.get(OrderRequestLogFilter.TRACE_KEY));
            response.setStatus(status);
        });
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(MDC.get(OrderRequestLogFilter.TRACE_KEY)).isNull();
    }
}
