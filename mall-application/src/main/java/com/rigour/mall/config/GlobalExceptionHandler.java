package com.rigour.mall.config;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.BusinessError;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.usecase.operations.BannerFieldError;
import com.rigour.mall.usecase.operations.HomeFieldError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;

/**
 * 全应用统一异常处理，所有控制器错误统一返回 RFC 9457 ProblemDetail（application/problem+json）。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    public record FieldViolation(String field, String code, String message) {}

    private final StaffPlatform staff;

    public GlobalExceptionHandler(StaffPlatform staff) {
        this.staff = staff;
    }

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ProblemDetail> handleBiz(BizException ex, HttpServletRequest req) {
        recordAuditIfStaff(req, ex.getMessage());
        String name = switch (ex) {
            case BannerFieldError field -> field.field();
            case HomeFieldError field -> field.field();
            case BizException.InvalidField field -> field.field();
            default -> null;
        };
        var errors = name == null ? null : List.of(new FieldViolation(name, ex.errorCode().name(), ex.getMessage()));
        return problem(ex.httpStatus(), ex.errorCode().name(), ex.getMessage(), errors, ex.reason());
    }

    @ExceptionHandler(StaffPlatform.Problem.class)
    public ResponseEntity<ProblemDetail> handleStaffProblem(
            StaffPlatform.Problem ex, HttpServletRequest req) {
        recordAuditIfStaff(req, ex.getMessage());
        String code = mapStatusToCode(ex.status());
        return problem(ex.status(), code, ex.getMessage(), null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException ex) {
        List<FieldViolation> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(this::toViolation)
                .toList();
        return problem(
                HttpStatus.BAD_REQUEST.value(),
                ErrorCode.VALIDATION_FAILED.name(),
                validationDetail(errors),
                errors);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ProblemDetail> handleMethodValidation(HandlerMethodValidationException ex) {
        List<FieldViolation> errors = new ArrayList<>();
        for (var result : ex.getParameterValidationResults()) {
            if (result instanceof ParameterErrors parameter && parameter.hasFieldErrors()) {
                parameter.getFieldErrors().stream().map(this::toViolation).forEach(errors::add);
                continue;
            }
            String name = result.getMethodParameter().getParameterName();
            String field = name == null ? "request" : name;
            for (var error : result.getResolvableErrors()) {
                String message = error.getDefaultMessage() == null ? "字段不合法" : error.getDefaultMessage();
                errors.add(new FieldViolation(field, ErrorCode.INVALID_PARAMETER.name(),
                        businessRequest() ? RequestFieldIssue.detail(field, message) : message));
            }
        }
        if (errors.isEmpty()) {
            return problem(400, ErrorCode.INVALID_PARAMETER.name(), "请求参数格式错误或缺少必填项", null);
        }
        boolean fields = errors.stream().allMatch(error -> ErrorCode.VALIDATION_FAILED.name().equals(error.code()));
        String detail = fields ? validationDetail(errors)
                : businessRequest() ? errors.getFirst().message() : "请求参数格式错误或缺少必填项";
        return problem(400, fields ? ErrorCode.VALIDATION_FAILED.name() : ErrorCode.INVALID_PARAMETER.name(),
                detail, errors);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraint(ConstraintViolationException ex) {
        List<FieldViolation> errors = ex.getConstraintViolations().stream()
                .map(v -> new FieldViolation(
                        v.getPropertyPath().toString(),
                        ErrorCode.VALIDATION_FAILED.name(),
                        businessRequest() ? RequestFieldIssue.detail(v.getPropertyPath().toString(), v.getMessage()) : v.getMessage()))
                .toList();
        return problem(
                HttpStatus.BAD_REQUEST.value(),
                ErrorCode.VALIDATION_FAILED.name(),
                validationDetail(errors),
                errors);
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MissingRequestHeaderException.class,
            MissingServletRequestPartException.class,
            MultipartException.class,
            MethodArgumentTypeMismatchException.class,
            IllegalArgumentException.class
    })
    public ResponseEntity<ProblemDetail> handleBadRequest(Exception ex, HttpServletRequest req) {
        String detail = "请求参数格式错误或缺少必填项";
        if (bannerRequest(req)) {
            String field = switch (ex) {
                case MissingServletRequestPartException missing -> missing.getRequestPartName();
                case MissingRequestHeaderException missing -> missing.getHeaderName();
                case MissingServletRequestParameterException missing -> missing.getParameterName();
                case MethodArgumentTypeMismatchException invalid -> invalid.getName();
                default -> "config";
            };
            if (ex.getCause() instanceof JacksonException json && !json.getPath().isEmpty()) {
                field = json.getPath().getFirst().getPropertyName();
            }
            return problem(400, ErrorCode.INVALID_PARAMETER.name(), detail,
                    List.of(new FieldViolation(field == null ? "config" : field, "INVALID_PARAMETER", detail)));
        }
        if (businessRequest()) {
            var issue = RequestFieldIssue.describe(ex);
            if (issue != null) {
                return problem(400, ErrorCode.INVALID_PARAMETER.name(), issue.message(), List.of(issue));
            }
            if (ex instanceof HttpMessageNotReadableException) {
                detail = "请填写完整的请求内容，并检查各字段格式";
            }
        }
        return problem(400, ErrorCode.INVALID_PARAMETER.name(), detail, null);
    }

    private static boolean businessRequest() {
        return MDC.get(OrderRequestLogFilter.TRACE_KEY) != null || MDC.get(CatalogRequestLogFilter.TRACE_KEY) != null;
    }

    private static String validationDetail(List<FieldViolation> errors) {
        if (!businessRequest() || errors.isEmpty()) return "请求参数校验未通过";
        return errors.getFirst().message();
    }

    private static boolean bannerRequest(HttpServletRequest req) {
        String path = req.getRequestURI().substring(req.getContextPath().length());
        return path.equals("/api/admin/v1/home/banner-interval") || path.equals("/api/admin/v1/banners")
                || path.startsWith("/api/admin/v1/banners/");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleUnsupportedMedia(HttpServletRequest req) {
        if (bannerRequest(req)) {
            String detail = "请以 multipart/form-data 提交，config 部分须为 application/json";
            return problem(400, ErrorCode.INVALID_PARAMETER.name(), detail,
                    List.of(new FieldViolation("config", "INVALID_PARAMETER", detail)));
        }
        return problem(415, ErrorCode.INVALID_PARAMETER.name(), "不支持的请求媒体类型", null);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ProblemDetail> handleUploadSize(HttpServletRequest req) {
        String path = req.getRequestURI().substring(req.getContextPath().length());
        String detail;
        if (bannerRequest(req)) {
            String message = "Banner 图片不得超过 8 MiB";
            return problem(413, ErrorCode.PAYLOAD_TOO_LARGE.name(), message,
                    List.of(new FieldViolation("image", "PAYLOAD_TOO_LARGE", message)));
        }
        if (path.startsWith("/api/admin/v1/supply/")) {
            detail = "入库文件或凭证图片不得超过 1 MiB";
        } else if (path.equals("/api/admin/v1/catalog/listings/imports")) {
            detail = "导入文件不得超过 8 MiB";
        } else {
            detail = "每张图片不得超过 8 MiB，整次请求不得超过 81 MiB";
        }
        return problem(HttpStatus.PAYLOAD_TOO_LARGE.value(), ErrorCode.PAYLOAD_TOO_LARGE.name(),
                detail, null);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleDataIntegrity(HttpServletRequest req) {
        String msg = "名称、编码或路径重复，或记录仍被其他数据使用";
        recordAuditIfStaff(req, msg);
        return problem(HttpStatus.CONFLICT.value(), ErrorCode.DUPLICATE_RESOURCE.name(), msg, null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied(HttpServletRequest req) {
        recordAuditIfStaff(req, "权限不足");
        return problem(HttpStatus.FORBIDDEN.value(), ErrorCode.FORBIDDEN.name(), "无权执行此操作", null);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> handleResponseStatus(ResponseStatusException ex) {
        int status = ex.getStatusCode().value();
        String detail = ex.getReason() != null ? ex.getReason() : HttpStatus.valueOf(status).getReasonPhrase();
        return problem(status, mapStatusToCode(status), detail, null);
    }

    // 路由匹配阶段尚未进入 Controller。仅处理在售、交易与财务，沿用框架判定的 Allow。
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMethod(HttpRequestMethodNotSupportedException ex, HttpServletRequest req) {
        String path = req.getRequestURI().substring(req.getContextPath().length());
        if (!businessRequest() || path.startsWith("/api/mini/v1/orders/") || path.startsWith("/api/admin/v1/orders/")) {
            return handleUnexpected(ex, req);
        }
        String detail = path.startsWith("/api/mini/v1/finance/invoices/")
                ? "小程序不支持对该发票执行此操作，请在我的发票中查看"
                : "此接口不支持该请求方式，请核对后重试";
        var failure = problem(405, ErrorCode.INVALID_PARAMETER.name(), detail, null);
        return ResponseEntity.status(failure.getStatusCode()).headers(failure.getHeaders()).headers(ex.getHeaders())
                .body(failure.getBody());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, HttpServletRequest req) {
        String catalogTraceId = MDC.get(CatalogRequestLogFilter.TRACE_KEY);
        if (MDC.get(OrderRequestLogFilter.TRACE_KEY) != null) {
            log.error("订单接口异常 traceId={} exceptionType={}", MDC.get(OrderRequestLogFilter.TRACE_KEY),
                    ex.getClass().getSimpleName());
        } else if (catalogTraceId != null) {
            log.error("商品接口异常 traceId={} exceptionType={}", catalogTraceId, ex.getClass().getSimpleName());
        } else {
            log.error("Unhandled exception on {} {}", req.getMethod(), req.getRequestURI(), ex);
        }
        return problem(
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                ErrorCode.INTERNAL_ERROR.name(),
                "服务暂时不可用，请稍后重试",
                null);
    }

    private FieldViolation toViolation(FieldError err) {
        String code = err.getCode() != null ? err.getCode().toUpperCase() : "INVALID";
        String msg = err.getDefaultMessage() != null ? err.getDefaultMessage() : "字段不合法";
        return new FieldViolation(err.getField(), code, businessRequest() ? RequestFieldIssue.detail(err.getField(), msg) : msg);
    }

    private ResponseEntity<ProblemDetail> problem(
            int status, String code, String detail, List<FieldViolation> errors) {
        return problem(status, code, detail, errors, null);
    }

    private ResponseEntity<ProblemDetail> problem(
            int status, String code, String detail, List<FieldViolation> errors, BusinessError reason) {
        if (businessRequest() && status == 500) {
            detail = "系统繁忙，请稍后重试";
        }
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status), detail);
        body.setProperty("code", code);
        // 禁止从中文文案反推原因。未知系统错误不能暴露内部失败环节。
        if (reason != null && status != 500) {
            body.setProperty("reason", reason.name());
            body.setProperty("reasonCode", reason.number());
        }
        String catalogTraceId = MDC.get(CatalogRequestLogFilter.TRACE_KEY);
        if (MDC.get(OrderRequestLogFilter.TRACE_KEY) != null) {
            String traceId = MDC.get(OrderRequestLogFilter.TRACE_KEY);
            log.warn("订单或财务请求未完成 traceId={} status={} code={} reasonCode={}",
                    traceId, status, code, reason == null ? null : reason.number());
            body.setProperty("traceId", traceId);
        } else if (catalogTraceId != null) {
            log.warn("商品请求未完成 traceId={} status={} code={} reasonCode={}",
                    catalogTraceId, status, code, reason == null ? null : reason.number());
            body.setProperty("traceId", catalogTraceId);
        }
        if (errors != null && !errors.isEmpty()) {
            body.setProperty("errors", errors);
        }
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(body);
    }

    private void recordAuditIfStaff(HttpServletRequest req, String message) {
        if (req.getAttribute("actor") instanceof StaffPlatform.Actor actor) {
            staff.record(
                    actor,
                    "系统请求",
                    "操作失败",
                    req.getMethod() + " " + req.getRequestURI() + " · " + message,
                    false);
        }
    }

    private String mapStatusToCode(int status) {
        return switch (status) {
            case 400 -> ErrorCode.INVALID_PARAMETER.name();
            case 401 -> ErrorCode.UNAUTHENTICATED.name();
            case 403 -> ErrorCode.FORBIDDEN.name();
            case 404 -> ErrorCode.NOT_FOUND.name();
            case 409 -> ErrorCode.STATE_CONFLICT.name();
            case 429 -> ErrorCode.RATE_LIMITED.name();
            default -> ErrorCode.INTERNAL_ERROR.name();
        };
    }
}
