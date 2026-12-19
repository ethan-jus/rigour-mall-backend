package com.rigour.mall.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class CatalogRequestLogFilter extends OncePerRequestFilter {
    static final String TRACE_KEY = "catalogTraceId";
    static final String RESULT_DETAILS = CatalogRequestLogFilter.class.getName() + ".result";
    private static final String WRITE_DETAILS = CatalogRequestLogFilter.class.getName() + ".write";

    private static final String ADMIN = "/api/admin/v1/catalog/";
    private static final String PROMOTIONS = "/api/admin/v1/promotions/";
    private static final String MINI = "/api/mini/v1/catalog/";
    private static final Pattern SALE_PRODUCT_NO = Pattern.compile(
            "ZS[1-9][0-9]{0,18}|SAL[0-9]{5,19}|SAL-(?:[0-9]{1,19}|[0-9]{13}-[0-9]{1,19}|[A-J](?:0[1-9]|1[0-2])[0-9]{9}-[0-9A-Z]{1,13})",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BUSINESS_CODE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    private static final Logger log = LoggerFactory.getLogger(CatalogRequestLogFilter.class);

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        return !path.startsWith(ADMIN) && !path.startsWith(PROMOTIONS) && !path.startsWith(MINI);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = UUID.randomUUID().toString();
        String path = request.getServletPath();
        String client = path.startsWith(MINI) ? "小程序" : "后台";
        String previous = MDC.get(TRACE_KEY);
        String operation = operation(path, request.getMethod());
        long startedAt = System.nanoTime();
        response.setHeader("X-Trace-Id", traceId);
        MDC.put(TRACE_KEY, traceId);
        try {
            log.info("商品接口请求 traceId={} client={} operation={} httpMethod={} input={}",
                    traceId, client, operation, request.getMethod(), requestDetails(request, path));
            chain.doFilter(request, response);
        } finally {
            log.info("商品接口响应 traceId={} client={} operation={} input={} result={} httpStatus={} durationMs={}",
                    traceId, client, operation, request.getAttribute(WRITE_DETAILS),
                    responseDetails(request, response), response.getStatus(),
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
            if (previous == null) {
                MDC.remove(TRACE_KEY);
            } else {
                MDC.put(TRACE_KEY, previous);
            }
        }
    }

    private static Object responseDetails(HttpServletRequest request, HttpServletResponse response) {
        String exportCount = response.getHeader("X-Export-Count");
        if (exportCount != null) {
            return Map.of("exportCount", exportCount);
        }
        return request.getAttribute(RESULT_DETAILS);
    }

    /**
     * 记录写操作上允许展示的业务字段。
     * 描述、图片对象键、幂等请求键和凭据不进入日志。
     *
     * @param request 当前 HTTP 请求
     * @param details 已校验的状态、版本和数量等字段
     * @param productCode 请求体中的商品业务编码，可为空
     * @param skuCode 请求体中的 SKU 业务编码，可为空
     */
    public static void recordWriteDetails(
            HttpServletRequest request, Map<String, ?> details, String productCode, String skuCode) {
        var approved = new LinkedHashMap<String, Object>(details);
        putBusinessCode(approved, "productCode", productCode);
        putBusinessCode(approved, "skuCode", skuCode);
        request.setAttribute(WRITE_DETAILS, approved);
    }

    private static Map<String, Object> requestDetails(HttpServletRequest request, String path) {
        var details = new LinkedHashMap<String, Object>();
        if (path.equals(ADMIN + "products/saleable-options")) {
            putAllowed(request, details, "scene", Set.of("LISTING", "PROMOTION"));
            details.put("masterStatus", "ACTIVE");
            details.put("enabled", true);
            details.put("paginated", false);
            return details;
        }
        if (path.startsWith(ADMIN + "listings/") && !path.equals(ADMIN + "listings/import-template")
                && !path.equals(ADMIN + "listings/imports") && !path.equals(ADMIN + "listings/supplier-options")
                && !path.equals(ADMIN + "listings/export")) {
            putPathNumber(details, path.substring((ADMIN + "listings/").length()));
        } else if (path.startsWith(MINI + "products/")) {
            putPathNumber(details, path.substring((MINI + "products/").length()));
        } else if (path.startsWith(PROMOTIONS + "rules/")) {
            putBusinessCode(details, "ruleNo", pathNumber(path.substring((PROMOTIONS + "rules/").length())));
        }
        if ((path.equals(ADMIN + "listing-images") || path.equals(ADMIN + "listings/imports"))
                && request.getContentLengthLong() >= 0) {
            details.put("requestSizeBytes", request.getContentLengthLong());
        }
        if ("DELETE".equals(request.getMethod())) {
            putBoundedNumber(request, details, "version", 19);
        }
        if (!"GET".equals(request.getMethod())) {
            return details;
        }
        for (String name : Set.of("keyword", "productName")) {
            if (request.getParameter(name) != null) {
                details.put(name + "Present", true);
            }
        }
        putBusinessCode(details, "categoryCode", request.getParameter("categoryCode"));
        putBusinessCode(details, "supplierCode", request.getParameter("supplierCode"));
        putSaleProductNo(details, request.getParameter("saleProductNo"));
        for (String name : Set.of("page", "size")) {
            putBoundedNumber(request, details, name, 10);
        }
        if (path.startsWith(PROMOTIONS)) {
            putAllowed(request, details, "status", Set.of("DRAFT", "ACTIVE", "DISABLED"));
        } else {
            putAllowed(request, details, "status", Set.of("PENDING", "ON_SALE", "OFF_SHELF"));
        }
        putAllowed(request, details, "sort", Set.of("DEFAULT", "PRICE_ASC", "HOT"));
        putAllowed(request, details, "scene", Set.of("LISTING", "PROMOTION"));
        putAllowed(request, details, "enabledOnly", Set.of("true", "false"));
        return details;
    }

    private static void putPathNumber(Map<String, Object> details, String remainder) {
        putSaleProductNo(details, pathNumber(remainder));
    }

    private static String pathNumber(String remainder) {
        int end = remainder.indexOf('/');
        return end < 0 ? remainder : remainder.substring(0, end);
    }

    static void putSaleProductNo(Map<String, Object> details, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        String candidate = value.strip();
        if (SALE_PRODUCT_NO.matcher(candidate).matches()) {
            details.put("saleProductNo", candidate.toUpperCase(Locale.ROOT));
        } else {
            details.put("saleProductNoPresent", true);
        }
    }

    static void putBusinessCode(Map<String, Object> details, String name, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        String candidate = value.strip();
        if (BUSINESS_CODE.matcher(candidate).matches()) {
            details.put(name, candidate);
        } else {
            details.put(name + "Present", true);
        }
    }

    private static void putAllowed(
            HttpServletRequest request, Map<String, Object> details, String name, Set<String> allowed) {
        String value = request.getParameter(name);
        if (value != null && allowed.contains(value)) {
            details.put(name, value);
        }
    }

    private static void putBoundedNumber(
            HttpServletRequest request, Map<String, Object> details, String name, int maxDigits) {
        String value = request.getParameter(name);
        if (value != null && !value.isEmpty() && value.length() <= maxDigits
                && value.chars().allMatch(digit -> digit >= '0' && digit <= '9')) {
            details.put(name, value);
        }
    }

    private static String operation(String path, String method) {
        if (path.equals(ADMIN + "listings")) {
            return "POST".equals(method) ? "新增货架" : "货架列表";
        }
        if (path.equals(ADMIN + "listings/import-template")) {
            return "下载在售导入模板";
        }
        if (path.equals(ADMIN + "listings/imports")) {
            return "批量导入在售商品";
        }
        if (path.equals(ADMIN + "listings/export")) {
            return "导出在售商品清单";
        }
        if (path.equals(ADMIN + "listings/supplier-options")) {
            return "在售商品供应商选项";
        }
        if (path.startsWith(ADMIN + "listings/")) {
            if (path.endsWith("/status")) {
                return "货架状态变更";
            }
            return switch (method) {
                case "PUT" -> "编辑货架";
                case "DELETE" -> "删除未发布货架";
                default -> "货架详情";
            };
        }
        if (path.equals(PROMOTIONS + "rules")) {
            return "POST".equals(method) ? "新增商品买赠" : "促销规则列表";
        }
        if (path.equals(PROMOTIONS + "default")) {
            return "保存默认满额赠";
        }
        if (path.startsWith(PROMOTIONS + "rules/")) {
            if (path.endsWith("/status")) {
                return "促销规则状态变更";
            }
            return switch (method) {
                case "PUT" -> "编辑商品买赠";
                case "DELETE" -> "删除商品买赠";
                default -> "促销规则详情";
            };
        }
        if (path.equals(ADMIN + "listing-images")) {
            return "上传商品效果图";
        }
        if (path.equals(ADMIN + "products/saleable-options")) {
            return "在售与促销选品";
        }
        if (path.equals(ADMIN + "products/options")) {
            return "货架选品";
        }
        if (path.equals(ADMIN + "categories/options") || path.equals(MINI + "categories")) {
            return "品类选项";
        }
        if (path.equals(MINI + "products")) {
            return "公开商品列表";
        }
        if (path.startsWith(MINI + "products/")) {
            return "公开商品详情";
        }
        return "商品接口";
    }
}
