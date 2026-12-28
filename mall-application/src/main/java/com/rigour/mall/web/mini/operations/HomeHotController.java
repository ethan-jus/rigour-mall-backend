package com.rigour.mall.web.mini.operations;

import com.rigour.mall.usecase.operations.HomeHotReads;
import com.rigour.mall.usecase.operations.HomeHotReads.Home;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/mini/v1/home/hot-products")
@Tag(name = "小程序首页热销推荐")
class HomeHotController {
    private final HomeHotReads reads;

    HomeHotController(HomeHotReads reads) {
        this.reads = reads;
    }

    @GetMapping
    @Operation(summary = "读取首页热销推荐商品：手动模式返回生效且在排期内的两列排位，自动模式按成交订单数倒序两列排位",
            description = "自动模式成交数及排名最多延迟 5 分钟，商品可售性与推荐配置实时判断。")
    @ApiResponse(responseCode = "200", description = "无推荐商品时 items 为空数组", useReturnTypeSchema = true)
    Home home() {
        return reads.home();
    }
}
