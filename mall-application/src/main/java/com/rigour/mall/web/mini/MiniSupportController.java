package com.rigour.mall.web.mini;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.support.api.SupportDesk;
import com.rigour.mall.support.api.SupportDesk.*;
import io.swagger.v3.oas.annotations.Parameter;
import java.time.LocalDateTime;
import java.util.List;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/mini/v1/support")
@SecurityRequirement(name = "miniBearer")
class MiniSupportController {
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

    @GetMapping("/settings")
    Settings settings() {
        return desk.settings();
    }

    @GetMapping("/tickets")
    MyPage mine(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
              @RequestParam(defaultValue = "1") int page) {
        var result = desk.mine(buyer.userId(), page);
        return new MyPage(result.rows().stream().map(MyTicket::from).toList(), result.total(), result.page(), result.counts());
    }

    @PostMapping("/tickets")
    Write submit(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                 @RequestHeader("Idempotency-Key") String key, @RequestBody Submission submission) {
        return desk.submit(buyer.userId(), submission, key);
    }

    @GetMapping("/tickets/{id}")
    MyConversation detail(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                        @PathVariable long id) {
        var result = desk.forCustomer(buyer.userId(), id);
        return new MyConversation(MyTicket.from(result.ticket()),
                result.messages().stream().filter(m -> !"NOTE".equals(m.kind())).toList());
    }

    @PostMapping("/tickets/{id}/{action}")
    Write respond(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                  @PathVariable long id, @PathVariable CustomerAction action,
                  @RequestHeader("Idempotency-Key") String key, @RequestBody Change change) {
        return desk.respond(buyer.userId(), id, action, change, key);
    }
}
