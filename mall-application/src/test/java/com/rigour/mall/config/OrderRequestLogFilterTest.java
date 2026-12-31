package com.rigour.mall.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class OrderRequestLogFilterTest {
    private static final String MINI = "/api/mini/v1/trade/orders/";

    @Test
    void distinguishesPrepaymentAndCancellationFromReadOnlyDetail(CapturedOutput out) throws Exception {
        trace("POST", MINI + "DD123/payments", 409);
        trace("POST", MINI + "DD123/repayments", 200);
        trace("POST", MINI + "DD123/cancel", 204);
        trace("GET", MINI + "credit-summary", 200);
        trace("PUT", "/api/admin/v1/credit/account-rules", 200);
        trace("GET", "/api/admin/v1/credit/account-rules", 200);
        assertThat(out.getOut()).contains("operation=发起微信预支付", "operation=取消现金订单", "orderNo=DD123",
                        "operation=查询会员账期汇总", "httpStatus=409", "httpStatus=204")
                .contains("operation=发起微信账期还款")
                .contains("operation=查询支付与账期", "operation=保存支付与账期")
                .doesNotContain("operation=订单详情", "取消未支付订单");
    }

    @Test
    void tracesOnlyTheReminderHistoryRouteWithoutQueryValues(CapturedOutput out) throws Exception {
        String path = "/api/mini/v1/trade/credit-reminders";
        trace("GET", path, 200);
        trace("GET", path, 401);
        assertThat(out.getOut()).contains("operation=查询本人站内还款提醒记录", "httpStatus=200", "httpStatus=401")
                .doesNotContain("secret-key", "secret-query");
        var other = new MockHttpServletRequest("GET", path + "-other");
        other.setServletPath(path + "-other");
        assertThat(new OrderRequestLogFilter(mock(RedisConnectionFactory.class)).shouldNotFilter(other)).isTrue();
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

    @Test
    void connectionFailureBeforeDispatchKeepsTheTraceAndNeverEchoesInternalData() throws Exception {
        var filter = new OrderRequestLogFilter(mock(RedisConnectionFactory.class));
        for (String path : java.util.List.of("/api/mini/v1/trade/cart/items", MINI + "DD123", "/api/admin/v1/finance/invoices")) {
            var request = new MockHttpServletRequest("GET", path);
            request.setServletPath(path);
            var response = new MockHttpServletResponse();
            filter.doFilter(request, response, (req, res) -> {
                throw new RedisConnectionFailureException("private-host");
            });
            var body = JsonMapper.shared().readTree(response.getContentAsString());
            assertThat(response.getStatus()).isEqualTo(500);
            assertThat(body.path("code").asString()).isEqualTo("INTERNAL_ERROR");
            assertThat(body.path("detail").asString()).isEqualTo("系统繁忙，请稍后重试");
            assertThat(body.path("traceId").asString()).isNotBlank().isEqualTo(response.getHeader("X-Trace-Id"));
            assertThat(response.getContentAsString()).doesNotContain("private-host", "reasonCode");
            assertThat(MDC.get(OrderRequestLogFilter.TRACE_KEY)).isNull();
        }
    }

    @Test
    void neverSwallowsUnrelatedFailuresOrRewritesStartedResponses() throws Exception {
        var filter = new OrderRequestLogFilter(mock(RedisConnectionFactory.class));
        var request = new MockHttpServletRequest();
        request.setServletPath(MINI + "DD123");
        var response = new MockHttpServletResponse();
        var bug = new IllegalStateException();
        assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> { throw bug; })).isSameAs(bug);
        var cache = new RedisConnectionFailureException("unavailable");
        request.setAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE, new Object());
        assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> { throw cache; })).isSameAs(cache);
        request.removeAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE);
        response.setStatus(401);
        response.flushBuffer();
        assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> { throw cache; })).isSameAs(cache);
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(MDC.get(OrderRequestLogFilter.TRACE_KEY)).isNull();
    }

    private static void trace(String method, String path, int status) throws Exception {
        var request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        request.addHeader("Idempotency-Key", "secret-key");
        request.addParameter("keyword", "secret-query");
        var response = new MockHttpServletResponse();
        new OrderRequestLogFilter(mock(RedisConnectionFactory.class)).doFilter(request, response, (req, res) -> {
            String trace = response.getHeader("X-Trace-Id");
            assertThat(trace).isNotBlank();
            assertThat(UUID.fromString(trace).toString()).isEqualTo(MDC.get(OrderRequestLogFilter.TRACE_KEY));
            response.setStatus(status);
        });
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(MDC.get(OrderRequestLogFilter.TRACE_KEY)).isNull();
    }
}
