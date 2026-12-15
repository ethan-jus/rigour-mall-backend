package com.rigour.mall.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** 记录后台查询和小程序成交的经过范围约束的入参和结果摘要，避免输出个人资料或签名地址。 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 21)
public class OrderRequestLogFilter extends OncePerRequestFilter {
    static final String TRACE_KEY = "orderTraceId";
    private static final String RESULT = OrderRequestLogFilter.class.getName() + ".result";
    private static final String BASE = "/api/admin/v1/trade/orders";
    private static final String MINI = "/api/mini/v1/trade/orders";
    private static final Pattern BUSINESS_NUMBER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,31}");
    private static final Pattern QUERY_VALUE = Pattern.compile("[A-Z_0-9-]{1,24}");
    private static final Logger LOG = LoggerFactory.getLogger(OrderRequestLogFilter.class);

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if ("POST".equals(request.getMethod())) {
            return !MINI.equals(request.getServletPath()) && !(MINI + "/quote").equals(request.getServletPath());
        }
        return !request.getMethod().equals("GET") || !(request.getServletPath().equals(BASE)
                || request.getServletPath().startsWith(BASE + "/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = UUID.randomUUID().toString();
        String operation = switch (request.getServletPath()) {
            case MINI -> "提交订单";
            case MINI + "/quote" -> "订单预结算";
            case BASE -> "订单列表";
            default -> "订单详情";
        };
        long start = System.nanoTime();
        response.setHeader("X-Trace-Id", traceId);
        try (var ignored = MDC.putCloseable(TRACE_KEY, traceId)) {
            LOG.info("订单接口请求 traceId={} operation={} input={}", traceId, operation, input(request));
            try {
                chain.doFilter(request, response);
            } finally {
                LOG.info("订单接口响应 traceId={} operation={} result={} httpStatus={} durationMs={}",
                        traceId, operation, request.getAttribute(RESULT), response.getStatus(),
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            }
        }
    }

    /** 记录 Controller 给出的已脱敏响应摘要。 */
    public static void result(HttpServletRequest request, Map<String, ?> summary) {
        request.setAttribute(RESULT, Map.copyOf(summary));
    }

    private static Map<String, Object> input(HttpServletRequest request) {
        var fields = new LinkedHashMap<String, Object>();
        String path = request.getServletPath();
        if (path.startsWith(MINI)) {
            return Map.of("提供请求号", request.getHeader("Idempotency-Key") != null);
        }
        if (path.length() > BASE.length() + 1) {
            String number = path.substring(BASE.length() + 1);
            if (BUSINESS_NUMBER.matcher(number).matches()) {
                fields.put("orderNo", number);
            }
        }
        if (request.getParameter("keyword") != null) {
            fields.put("keywordPresent", true);
        }
        if (request.getParameter("focusAfterSaleNo") != null) {
            fields.put("focusAfterSaleNoPresent", true);
        }
        for (String name : new String[]{"settlementMode", "displayStatus", "paymentStatus", "orderDate",
                "paymentStage", "collectionGroup", "page", "size"}) {
            String value = request.getParameter(name);
            if (value != null && QUERY_VALUE.matcher(value).matches()) {
                fields.put(name, value);
            }
        }
        return fields;
    }
}
