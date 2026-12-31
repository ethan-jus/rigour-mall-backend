package com.rigour.mall.config;

import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.PrefixedId;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.Lifecycle;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;
import tools.jackson.databind.json.JsonMapper;

/** 记录订单操作、账期、合同和小程序成交的经过范围约束的入参和结果摘要，避免输出个人资料或签名地址。 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 21)
public class OrderRequestLogFilter extends OncePerRequestFilter {
    static final String TRACE_KEY = "orderTraceId";
    private static final String RESULT = OrderRequestLogFilter.class.getName() + ".result";
    private static final String BASE = "/api/admin/v1/trade/orders";
    private static final String RULES = "/api/admin/v1/trade/order-cash-discount-rules";
    private static final String CREDIT = "/api/admin/v1/credit/account-rules";
    private static final String TEMPLATES = "/api/admin/v1/contract/templates";
    private static final String MINI = "/api/mini/v1/trade/orders";
    private static final String CREDIT_REMINDERS = "/api/mini/v1/trade/credit-reminders";
    private static final String APPROVALS = "/api/mini/v1/trade/order-approvals";
    private static final String CLUBS = "/api/mini/v1/trade/order-club-options";
    private static final String ADDRESSES = "/api/mini/v1/trade/order-address-options";
    private static final PrefixedId ORDER_NUMBER = new PrefixedId("DD");
    private static final PrefixedId REFUND_NUMBER = new PrefixedId("TK");
    private static final Pattern REFUND_RETRY = Pattern.compile("/api/admin/v1/orders/([^/]+)/refunds/([^/]+)/retries");
    private static final Pattern MINI_ORDER = Pattern.compile(MINI + "/([^/]+)(?:/.*)?");
    private static final Pattern AFTER_SALE = Pattern.compile("/api/(admin|mini)/v1/orders/[^/]+/after-sales(?:/.*)?");
    private static final Pattern BUSINESS_NUMBER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,31}");
    private static final Pattern QUERY_VALUE = Pattern.compile("[A-Z_0-9-]{1,24}");
    private static final Logger LOG = LoggerFactory.getLogger(OrderRequestLogFilter.class);

    private final RedisConnectionFactory connections;

    public OrderRequestLogFilter(RedisConnectionFactory connections) {
        this.connections = connections;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        return !(AFTER_SALE.matcher(path).matches() || REFUND_RETRY.matcher(path).matches()
                || resource(path, "/api/admin/v1/finance") || resource(path, "/api/mini/v1/finance")
                || resource(path, "/api/mini/v1/trade/cart")
                || resource(path, APPROVALS) || resource(path, MINI) || path.equals("/api/mini/v1/trade/order-credit-options") || resource(path, CREDIT)
                || path.equals(CREDIT_REMINDERS) || path.equals("/api/mini/v1/trade/order-contracts") || path.equals(CLUBS) || path.equals(ADDRESSES)
                || resource(path, BASE) || resource(path, RULES) || resource(path, TEMPLATES));
    }

    private static boolean resource(String path, String root) {
        return path.equals(root) || path.startsWith(root + "/");
    }

    private static String operation(String path, String method) {
        if (AFTER_SALE.matcher(path).matches()) {
            return method + " 订单售后";
        }
        if (REFUND_RETRY.matcher(path).matches()) return "重试失败退款";
        if (path.startsWith(MINI + "/") && path.endsWith("/repayments")) {
            return "发起微信账期还款";
        }
        if (path.startsWith(MINI + "/") && path.endsWith("/payments")) return "发起微信预支付";
        if (resource(path, "/api/mini/v1/trade/cart")) return method + " 购物车";
        if (path.startsWith(MINI + "/") && path.endsWith("/refunds/estimate")) return "试算订单退款金额";
        if (path.startsWith(MINI + "/") && path.endsWith("/refunds")) {
            return "POST".equals(method) ? "提交订单退货退款申请" : "查询订单退款进度";
        }
        if (path.contains("/finance/")) {
            return method + (path.contains("/invoices") ? " 发票管理" : path.contains("/payables") ? " 供应商账款" : " 订单账款");
        }
        if (resource(path, RULES)) {
            if (path.equals(RULES + "/regions")) {
                return "查询折扣省市范围";
            }
            return switch (method) {
                case "POST" -> "新增现金折扣规则";
                case "PUT" -> "编辑现金折扣规则";
                case "PATCH" -> "切换现金折扣状态";
                case "DELETE" -> "删除现金折扣规则";
                default -> path.equals(RULES) ? "现金折扣列表" : "现金折扣详情";
            };
        }
        if (resource(path, TEMPLATES)) {
            if ("POST".equals(method)) {
                return path.endsWith("/publication") ? "生效合同版本" : "确认合同正文";
            }
            return path.equals(TEMPLATES) ? "合同模板列表" : "合同模板与版本";
        }
        return switch (path) {
            case CLUBS -> "查询下单俱乐部";
            case ADDRESSES -> "查询可用收货地址";
            case MINI -> "GET".equals(method) ? "查询会员订单" : "提交订单";
            case "/api/mini/v1/trade/order-credit-options" -> "查询账期档位";
            case CREDIT_REMINDERS -> "查询本人站内还款提醒记录";
            case "/api/mini/v1/trade/order-contracts" -> "查询本人订单合同列表";
            case APPROVALS + "/send" -> "发送负责人验证码";
            case APPROVALS + "/verify" -> "核验负责人验证码";
            case MINI + "/credit-summary" -> "查询会员账期汇总";
            case MINI + "/submission-result" -> "查询订单提交结果";
            case MINI + "/quote" -> "订单预结算";
            case MINI + "/quote/contract-seal" -> "刷新原报价电子章";
            case CREDIT + "/risk" -> "保存内部风控";
            case CREDIT -> "PUT".equals(method) ? "保存支付与账期" : "查询支付与账期";
            case BASE -> "订单列表";
            case BASE + "/export" -> "导出订单";
            default -> {
                if (path.endsWith("/cancel")) yield "取消现金订单";
                if (path.endsWith("/reminders")) yield "提醒发货";
                if (path.endsWith("/acceptance")) yield "下单人确认收货";
                if (path.endsWith("/logistics")) yield "查询订单物流";
                if (path.endsWith("/contract")) {
                    yield "查询订单合同";
                }
                if (path.endsWith("/price-adjustments")) {
                    yield "订单销售折扣";
                }
                yield "DELETE".equals(method) ? "删除订单" : "订单详情";
            }
        };
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = UUID.randomUUID().toString();
        String operation = operation(request.getServletPath(), request.getMethod());
        long start = System.nanoTime();
        response.setHeader("X-Trace-Id", traceId);
        try (var ignored = MDC.putCloseable(TRACE_KEY, traceId)) {
            LOG.info("订单接口请求 traceId={} operation={} input={}", traceId, operation, input(request));
            try {
                chain.doFilter(request, response);
            } catch (RuntimeException failure) {
                // 认证阶段连接不可用时尚未进入 MVC，沿用商城 500 契约。不能放行、重试或覆盖业务响应。
                if (response.isCommitted() || request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) != null
                        || !cacheUnavailable(failure)) {
                    throw failure;
                }
                LOG.error("订单请求进入业务前失败 traceId={} exceptionType={}", traceId, failure.getClass().getSimpleName());
                response.resetBuffer();
                response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                response.getWriter().write(JsonMapper.shared().writeValueAsString(Map.of(
                        "title", "Internal Server Error", "status", 500, "code", ErrorCode.INTERNAL_ERROR.name(),
                        "detail", "系统繁忙，请稍后重试", "traceId", traceId)));
            } finally {
                LOG.info("订单接口响应 traceId={} operation={} result={} httpStatus={} durationMs={}",
                        traceId, operation, summary(request, response), response.getStatus(),
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            }
        }
    }

    private boolean cacheUnavailable(RuntimeException failure) {
        return failure instanceof RedisConnectionFailureException || failure instanceof RedisSystemException
                || failure instanceof QueryTimeoutException
                || (failure instanceof IllegalStateException && connections instanceof Lifecycle lifecycle
                    && !lifecycle.isRunning());
    }

    private static Object summary(HttpServletRequest request, HttpServletResponse response) {
        var value = request.getAttribute(RESULT);
        return value == null ? Map.of("响应状态码", response.getStatus()) : value;
    }

    /** 记录 Controller 给出的已脱敏响应摘要。 */
    public static void result(HttpServletRequest request, Map<String, ?> summary) {
        request.setAttribute(RESULT, Map.copyOf(summary));
    }

    private static Map<String, Object> input(HttpServletRequest request) {
        var fields = new LinkedHashMap<String, Object>();
        String path = request.getServletPath();
        fields.put("提供请求号", request.getHeader("Idempotency-Key") != null);
        var retry = REFUND_RETRY.matcher(path);
        if (retry.matches()) {
            if (ORDER_NUMBER.parse(retry.group(1)).isPresent()) fields.put("orderNo", retry.group(1));
            if (REFUND_NUMBER.parse(retry.group(2)).isPresent()) fields.put("refundNo", retry.group(2));
            return fields;
        }
        if (path.equals(CREDIT_REMINDERS) || path.startsWith(MINI) || resource(path, APPROVALS) || AFTER_SALE.matcher(path).matches()) {
            var order = MINI_ORDER.matcher(path);
            if (order.matches() && ORDER_NUMBER.parse(order.group(1)).isPresent()) fields.put("orderNo", order.group(1));
            return fields;
        }
        fields.put("请求方法", request.getMethod());
        if (path.contains("/finance/")) {
            String[] parts = path.substring(path.indexOf("/finance/") + 9).split("/");
            for (int index = 0; index < parts.length; index++) {
                if (BUSINESS_NUMBER.matcher(parts[index]).matches()) fields.put("业务路径" + index, parts[index]);
            }
            // 文件由控制器校验，过滤器不提前解析 multipart，也不记录原件和临时链接。
            if (request.getContentType() != null && request.getContentType().startsWith("multipart/")) return fields;
        }
        for (String root : new String[]{BASE, RULES, TEMPLATES}) {
            if (path.startsWith(root + "/") && !path.equals(BASE + "/export")) {
                String[] parts = path.substring(root.length() + 1).split("/");
                if (parts.length > 0 && BUSINESS_NUMBER.matcher(parts[0]).matches()) {
                    fields.put(root.equals(BASE) ? "orderNo" : root.equals(RULES) ? "ruleId" : "templateCode", parts[0]);
                }
                if (parts.length > 2 && !"with-seal".equals(parts[2]) && BUSINESS_NUMBER.matcher(parts[2]).matches()) {
                    fields.put("versionId", parts[2]);
                }
            }
        }
        // 合同正文及电子章由授权后的控制器接收，过滤器不提前读取多段请求。
        if (path.startsWith(TEMPLATES + "/") && request.getContentType() != null
                && request.getContentType().startsWith("multipart/")) return fields;
        if (request.getParameter("keyword") != null) {
            fields.put("keywordPresent", true);
        }
        if (request.getParameter("focusAfterSaleNo") != null) {
            fields.put("focusAfterSaleNoPresent", true);
        }
        for (String name : new String[]{"invoiceType", "businessType", "settlementMode", "displayStatus", "paymentStatus", "orderDate",
                "paymentStage", "collectionGroup", "page", "size", "version", "status"}) {
            String value = request.getParameter(name);
            if (value != null && QUERY_VALUE.matcher(value).matches()) {
                fields.put(name, value);
            }
        }
        return fields;
    }
}
