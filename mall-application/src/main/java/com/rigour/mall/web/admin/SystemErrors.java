package com.rigour.mall.web.admin;

import com.rigour.mall.identity.api.StaffPlatform;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice(assignableTypes = {SystemController.class, AuditController.class})
class SystemErrors {
    private final StaffPlatform staff;

    SystemErrors(StaffPlatform staff) {
        this.staff = staff;
    }

    @ExceptionHandler(StaffPlatform.Problem.class)
    ResponseEntity<ProblemDetail> problem(StaffPlatform.Problem ex, HttpServletRequest req) {
        return failure(ex.status(), ex.getMessage(), req);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ProblemDetail> conflict(HttpServletRequest req) {
        return failure(409, "名称、编码或路径重复，或记录仍被其他数据使用", req);
    }

    private ResponseEntity<ProblemDetail> failure(
            int status, String message, HttpServletRequest req) {
        if (req.getAttribute("actor") instanceof StaffPlatform.Actor actor)
            staff.record(
                    actor,
                    "系统管理",
                    "操作失败",
                    req.getMethod() + " " + req.getRequestURI() + " · " + message,
                    false);
        var detail = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status), message);
        return ResponseEntity.status(status).body(detail);
    }
}
