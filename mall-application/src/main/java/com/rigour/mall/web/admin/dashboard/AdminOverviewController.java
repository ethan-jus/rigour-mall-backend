package com.rigour.mall.web.admin.dashboard;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.dashboard.Overview;
import com.rigour.mall.usecase.dashboard.OverviewQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@Tag(name = "综合看板")
@RestController
@RequestMapping("/api/admin/v1/overview")
@PreAuthorize("hasAuthority('overview')")
class AdminOverviewController {
    private final OverviewQuery query;

    AdminOverviewController(OverviewQuery query) {
        this.query = query;
    }

    @Operation(summary = "查询综合看板统计和待办")
    @GetMapping
    Overview snapshot(@RequestAttribute Actor actor) {
        return query.read(actor);
    }

    @Operation(summary = "查询指定仓库的待出库明细")
    @GetMapping("/warehouses/{warehouse}/pending/{line}")
    Overview.Detail detail(@RequestAttribute Actor actor, @PathVariable long warehouse, @PathVariable long line) {
        return query.detail(actor, warehouse, line);
    }

    @Operation(summary = "复核待出库任务当前状态")
    @GetMapping("/warehouses/{warehouse}/pending/{line}/check")
    Overview.Pending check(@RequestAttribute Actor actor, @PathVariable long warehouse, @PathVariable long line) {
        return query.check(actor, warehouse, line);
    }
}
