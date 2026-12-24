package com.rigour.mall.web.mini;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.support.api.SupportDesk;
import com.rigour.mall.support.api.SupportDesk.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "我的工单")
@RestController
@RequestMapping("/api/mini/v1/support")
@SecurityRequirement(name = "miniBearer")
class MiniSupportController {
    record CustomerTicketAction(
            @Schema(description = "本人当前工单版本号", requiredMode = Schema.RequiredMode.REQUIRED) long version,
            @Schema(description = "追加消息或重新打开原因，message 和 reopen 时必填，最多 4000 字") String text,
            @Schema(description = "确认处理结果时必填，true 为已解决，false 为继续处理") Boolean resolved) {}

    private final SupportDesk desk;

    MiniSupportController(SupportDesk desk) {
        this.desk = desk;
    }

    // 小程序单独投影，不传递后台账号列表、分派 ID、会员电话等管理字段。
    record MyTicket(long id, String ticketNo, String subject, String category, Status status, String clubName,
                    String orderNo, String agentName, String preview, String result, LocalDateTime resultAt,
                    LocalDateTime createdAt, LocalDateTime updatedAt, long version) {
        static MyTicket from(Ticket row) {
            return new MyTicket(row.id(), row.ticketNo(), row.subject(), row.category(), row.status(), row.clubName(),
                    row.orderNo(), row.agentName(), row.preview(), row.result(), row.resultAt(), row.createdAt(),
                    row.updatedAt(), row.version());
        }
    }
    record MyPage(List<MyTicket> rows, long total, int page, List<Count> counts) {}
    record MyConversation(MyTicket ticket, List<Message> messages) {}

    @Operation(summary = "查询客服接待设置")
    @GetMapping("/settings")
    Settings settings() {
        return desk.settings();
    }

    @Operation(summary = "分页查询我的工单")
    @GetMapping("/tickets")
    MyPage mine(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
              @RequestParam(defaultValue = "1") int page) {
        var result = desk.mine(buyer.userId(), page);
        return new MyPage(result.rows().stream().map(MyTicket::from).toList(), result.total(), result.page(), result.counts());
    }

    @Operation(summary = "提交客服工单")
    @PostMapping("/tickets")
    Write submit(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                 @RequestHeader("Idempotency-Key") String key, @RequestBody Submission submission) {
        return desk.submit(buyer.userId(), submission, key);
    }

    @Operation(summary = "查询本人会话记录")
    @GetMapping("/tickets/{id}")
    MyConversation detail(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                        @PathVariable long id) {
        var result = desk.forCustomer(buyer.userId(), id);
        return new MyConversation(MyTicket.from(result.ticket()),
                result.messages().stream().filter(m -> !"NOTE".equals(m.kind())).toList());
    }

    @Operation(summary = "追加消息、确认结果或重新打开工单",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = "application/json", schema = @Schema(implementation = CustomerTicketAction.class))))
    @PostMapping("/tickets/{id}/{action}")
    Write respond(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                  @PathVariable long id,
                  @Parameter(description = "message 追加消息，confirm 确认处理结果，reopen 重新打开")
                  @PathVariable CustomerAction action,
                  @RequestHeader("Idempotency-Key") String key, @Parameter(hidden = true) @RequestBody Change change) {
        return desk.respond(buyer.userId(), id, action, change, key);
    }
}
