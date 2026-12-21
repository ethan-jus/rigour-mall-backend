package com.rigour.mall.web.mini.operations;

import com.rigour.mall.usecase.operations.AnnouncementReads;
import com.rigour.mall.usecase.operations.AnnouncementReads.Article;
import com.rigour.mall.usecase.operations.AnnouncementReads.Home;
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
@RequestMapping("/api/mini/v1/home/notices")
@Tag(name = "小程序首页公告")
class HomeNoticeController {
    private final AnnouncementReads reads;

    HomeNoticeController(AnnouncementReads reads) {
        this.reads = reads;
    }

    @GetMapping
    @Operation(summary = "读取已发布且在排期内的公告，开始包含、截止不包含")
    @ApiResponse(responseCode = "200", description = "无有效公告时 items 为空数组", useReturnTypeSchema = true)
    Home home() {
        return reads.home();
    }

    @GetMapping("/{id}")
    @Operation(summary = "获取公告正文，仅已发布且在排期内可读")
    @ApiResponse(responseCode = "200", description = "当前有效公告", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "不存在、未发布、已下线或不在排期",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    Article detail(@Parameter(schema = @Schema(type = "string")) @PathVariable long id) {
        return reads.article(id);
    }
}
