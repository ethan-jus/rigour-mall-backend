package com.rigour.mall.web.mini.operations;

import com.rigour.mall.usecase.operations.BannerReads;
import com.rigour.mall.usecase.operations.BannerReads.Article;
import com.rigour.mall.usecase.operations.BannerReads.Home;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/mini/v1/home/banners")
@Tag(name = "小程序首页轮播")
class HomeBannerController {
    private final BannerReads reads;

    HomeBannerController(BannerReads reads) {
        this.reads = reads;
    }

    @GetMapping
    @Operation(summary = "按配置顺序读取有效活动，开始包含、截止不包含")
    @ApiResponse(responseCode = "200", description = "无有效活动时 items 为空数组", useReturnTypeSchema = true)
    Home home() {
        return reads.home();
    }

    @GetMapping("/{id}")
    @Operation(summary = "获取图文活动，点击底部按钮前应重新请求并核对目标")
    @ApiResponse(responseCode = "200", description = "当前有效活动", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "不存在、已过期或暂不可用",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    Article detail(@Parameter(schema = @Schema(type = "string")) @PathVariable long id) {
        return reads.article(id);
    }
}
