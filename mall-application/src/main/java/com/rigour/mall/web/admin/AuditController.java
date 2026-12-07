package com.rigour.mall.web.admin;

import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.*;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/admin/v1/system/logs")
class AuditController {
    private final StaffPlatform staff;

    AuditController(StaffPlatform staff) {
        this.staff = staff;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('logs')")
    Page<Audit> logs(
            @RequestAttribute Actor actor,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "") String area,
            @RequestParam(defaultValue = "") String result,
            @RequestParam(required = false) LocalDate date,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return staff.audits(
                actor.access(), "logs", new AuditQuery(keyword, area, result, date, page, size));
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('logs')")
    AuditSummary summary(@RequestAttribute Actor actor) {
        return staff.auditSummary(actor.access());
    }

    @GetMapping("/export")
    @PreAuthorize("hasAuthority('logs.export')")
    @Transactional
    void export(
            @RequestAttribute Actor actor,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "") String area,
            @RequestParam(defaultValue = "") String result,
            @RequestParam(required = false) LocalDate date,
            HttpServletResponse response)
            throws IOException {
        var csv =
                new CsvExport(
                        response,
                        "system-audit.csv",
                        "日志编号",
                        "操作人",
                        "角色",
                        "操作模块",
                        "动作",
                        "对象",
                        "结果",
                        "IP",
                        "北京时间");
        int index = 1;
        Page<Audit> page;
        do {
            page =
                    staff.audits(
                            actor.access(),
                            "logs.export",
                            new AuditQuery(keyword, area, result, date, index, 100));
            for (var row : page.items())
                csv.row(
                        Long.toString(row.id()),
                        row.actorName(),
                        row.roles(),
                        row.area(),
                        row.actionName(),
                        row.target(),
                        row.result().equals("SUCCESS") ? "成功" : "失败",
                        row.ip(),
                        CsvExport.time(row.occurredAt()));
            index++;
        } while ((long) (index - 1) * 100 < page.total());
        staff.record(actor, "系统操作记录", "导出日志", page.total() + " 条", true);
    }
}
