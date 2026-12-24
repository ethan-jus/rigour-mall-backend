package com.rigour.mall.web.admin;

import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.support.api.SupportDesk;
import com.rigour.mall.support.api.SupportDesk.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@Tag(name = "客户服务")
@RestController
@RequestMapping("/api/admin/v1/support")
@PreAuthorize("hasAuthority('customerService')")
class AdminSupportController {
    // 两端仅展示各自动作使用的字段，避免与其他业务的 Change 模型重名。
    record StaffTicketAction(
            @Schema(description = "工单当前版本号，取自工单详情", requiredMode = Schema.RequiredMode.REQUIRED) long version,
            @Schema(description = "回复、内部备注或处理结果，reply、note、resolve 时必填，最多 4000 字") String text,
            @Schema(description = "接待员工的账号 ID，assign 时必填") Long agentId) {}

    private final SupportDesk desk;
    private final StaffPlatform staff;

    AdminSupportController(SupportDesk desk, StaffPlatform staff) {
        this.desk = desk;
        this.staff = staff;
    }

    @Operation(summary = "分页查询工单与会话")
    @GetMapping("/tickets")
    Page list(@RequestParam(defaultValue = "") String keyword, @RequestParam(defaultValue = "") String category,
              @RequestParam(defaultValue = "") String agent, @RequestParam(required = false) Status status,
              @RequestParam(defaultValue = "1") int page) {
        return desk.search(new Filter(keyword, category, agent, status, page));
    }

    @Operation(summary = "查询工单详情和内部备注")
    @GetMapping("/tickets/{id}")
    Conversation detail(@PathVariable long id) {
        return desk.forStaff(id);
    }

    @Operation(summary = "处理客服工单",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = StaffTicketAction.class))))
    @PostMapping("/tickets/{id}/{action}")
    @PreAuthorize("hasAuthority('customerService') and hasAuthority('customerService.' + #action.name())")
    @Transactional
    Write handle(@RequestAttribute Actor actor, @PathVariable long id,
                 @Parameter(description = "accept 接单，assign 分配，reply 回复，note 内部备注，resolve 提交处理结果")
                 @PathVariable StaffAction action,
                 @RequestHeader("Idempotency-Key") String key, @Parameter(hidden = true) @RequestBody Change change) {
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

    @Operation(summary = "查询客服设置")
    @GetMapping("/settings")
    Settings settings() {
        return desk.settings();
    }

    @Operation(summary = "保存客服设置")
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
