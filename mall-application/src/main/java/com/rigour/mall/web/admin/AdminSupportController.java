package com.rigour.mall.web.admin;

import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.support.api.SupportDesk;
import com.rigour.mall.support.api.SupportDesk.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/v1/support")
@PreAuthorize("hasAuthority('customerService')")
class AdminSupportController {
    private final SupportDesk desk;
    private final StaffPlatform staff;

    AdminSupportController(SupportDesk desk, StaffPlatform staff) {
        this.desk = desk;
        this.staff = staff;
    }

    @GetMapping("/tickets")
    Page list(@RequestParam(defaultValue = "") String keyword, @RequestParam(defaultValue = "") String category,
              @RequestParam(defaultValue = "") String agent, @RequestParam(required = false) Status status,
              @RequestParam(defaultValue = "1") int page) {
        return desk.search(new Filter(keyword, category, agent, status, page));
    }

    @GetMapping("/tickets/{id}")
    Conversation detail(@PathVariable long id) {
        return desk.forStaff(id);
    }

    @PostMapping("/tickets/{id}/{action}")
    @PreAuthorize("hasAuthority('customerService') and hasAuthority('customerService.' + #action.name())")
    @Transactional
    Write handle(@RequestAttribute Actor actor, @PathVariable long id, @PathVariable StaffAction action,
                 @RequestHeader("Idempotency-Key") String key, @RequestBody Change change) {
        var result = desk.handle(actor.access().id(), actor.access().name(), id, action, change, key);
        String label = switch (action) {
            case accept -> "接单";
            case assign -> "分配工单";
            case reply -> "发送回复";
            case note -> "保存内部备注";
            case resolve -> "提交处理结果";
        };
        if (!result.replayed()) staff.record(actor, "客户服务", label, Long.toString(id), true);
        return result;
    }

    @GetMapping("/settings")
    Settings settings() {
        return desk.settings();
    }

    @PutMapping("/settings")
    @PreAuthorize("hasAuthority('customerService') and hasAuthority('customerService.settings')")
    @Transactional
    Write configure(@RequestAttribute Actor actor, @RequestHeader("Idempotency-Key") String key,
                    @RequestBody Settings settings) {
        var result = desk.configure(actor.access().id(), settings, key);
        if (!result.replayed()) staff.record(actor, "客户服务", "保存客服设置", settings.nickname(), true);
        return result;
    }
}
