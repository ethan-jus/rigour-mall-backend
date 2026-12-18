package com.rigour.mall.web.admin.dashboard;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.dashboard.Overview;
import com.rigour.mall.usecase.dashboard.OverviewQuery;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/v1/overview")
@PreAuthorize("hasAuthority('overview')")
class AdminOverviewController {
    private final OverviewQuery query;

    AdminOverviewController(OverviewQuery query) {
        this.query = query;
    }

    @GetMapping
    Overview snapshot(@RequestAttribute Actor actor) {
        return query.read(actor);
    }

    @GetMapping("/warehouses/{warehouse}/pending/{line}")
    Overview.Detail detail(@RequestAttribute Actor actor, @PathVariable long warehouse, @PathVariable long line) {
        return query.detail(actor, warehouse, line);
    }

    @GetMapping("/warehouses/{warehouse}/pending/{line}/check")
    Overview.Pending check(@RequestAttribute Actor actor, @PathVariable long warehouse, @PathVariable long line) {
        return query.check(actor, warehouse, line);
    }
}
