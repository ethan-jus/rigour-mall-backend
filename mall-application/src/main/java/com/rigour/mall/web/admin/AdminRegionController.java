package com.rigour.mall.web.admin;

import com.rigour.mall.supply.api.WarehouseDirectory;
import com.rigour.mall.supply.api.WarehouseDirectory.Region;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 全国行政区划公共查询接口（省 / 市 / 区，复用 sys_region 表，任何已登录后台员工均可读取）。
 */
@Tag(name = "行政区划", description = "全国省市区国标行政区划公共字典查询")
@RestController
@RequestMapping("/api/admin/v1/system/regions")
@PreAuthorize("isAuthenticated()")
public class AdminRegionController {
    private final WarehouseDirectory warehouses;

    public AdminRegionController(WarehouseDirectory warehouses) {
        this.warehouses = warehouses;
    }

    @Operation(summary = "查询全量全国省市区行政区划列表")
    @GetMapping
    public List<Region> list() {
        return warehouses.regions();
    }
}
