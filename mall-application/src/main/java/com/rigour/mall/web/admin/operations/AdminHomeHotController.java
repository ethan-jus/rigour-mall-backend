package com.rigour.mall.web.admin.operations;

import com.rigour.mall.catalog.api.ListingCatalog.PublishedListing;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.operations.HomeHotReads;
import com.rigour.mall.usecase.operations.ManageHomeHot;
import com.rigour.mall.web.admin.operations.HomeHotRequests.ManualConfig;
import com.rigour.mall.web.admin.operations.HomeHotRequests.ModeRequest;
import com.rigour.mall.web.admin.operations.HomeHotRequests.ThresholdRequest;
import com.rigour.mall.web.admin.operations.HomeHotRequests.Visibility;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/v1")
@Tag(name = "首页热销推荐商品设置")
@ApiResponse(responseCode = "400", description = "参数无效",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "401", description = "需有效员工会话",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "403", description = "缺少全局页面或操作权限",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "409", description = "版本、状态、排期冲突或重复请求",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
public class AdminHomeHotController {
    @Schema(name = "HomeHotManualCreated")
    record Created(@Schema(type = "string") String id) {}

    private final HomeHotReads reads;
    private final ManageHomeHot manage;

    AdminHomeHotController(HomeHotReads reads, ManageHomeHot manage) {
        this.reads = reads;
        this.manage = manage;
    }

    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/home/hot-mode")
    @PreAuthorize("@bannerAccess.allowed(#actor)")
    @Operation(summary = "获取热销推荐模式、默认阈值和首页设置版本")
    HomeHotReads.ModeView mode(@Parameter(hidden = true) @RequestAttribute Actor actor) {
        return reads.mode();
    }

    @PutMapping("/home/hot-mode")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'hot.mode')")
    @Operation(summary = "切换按成交订单数推荐或手动配置，保留两套已保存配置")
    void mode(@Parameter(hidden = true) @RequestAttribute Actor actor, @Valid @RequestBody ModeRequest body) {
        manage.mode(actor, body.version(), body.mode());
    }

    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/home/hot-thresholds")
    @PreAuthorize("@bannerAccess.allowed(#actor)")
    @Operation(summary = "公开可买商品、成交订单数、阈值与入榜状态，按成交订单数倒序")
    HomeHotReads.ThresholdPage thresholds(@Parameter(hidden = true) @RequestAttribute Actor actor) {
        return reads.thresholds();
    }

    @PutMapping("/home/hot-thresholds/{saleProductNo}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'hot.threshold')")
    @Operation(summary = "保存单商品阈值，严格超过 N 才入榜")
    void threshold(@Parameter(hidden = true) @RequestAttribute Actor actor,
                   @PathVariable @Size(max = 40) String saleProductNo,
                   @Valid @RequestBody ThresholdRequest body) {
        manage.threshold(actor, saleProductNo, body.version(), body.threshold());
    }

    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/home/hot-manuals")
    @PreAuthorize("@bannerAccess.allowed(#actor)")
    @Operation(summary = "按排号、位置分页列出手动热销配置")
    HomeHotReads.ManualPage manuals(@Parameter(hidden = true) @RequestAttribute Actor actor,
                                    @RequestParam(defaultValue = "1") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        return reads.manuals(page, size);
    }

    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/home/hot-manuals/{id}")
    @PreAuthorize("@bannerAccess.allowed(#actor)")
    @Operation(summary = "查看手动热销配置详情")
    HomeHotReads.ManualRow manual(@Parameter(hidden = true) @RequestAttribute Actor actor,
                                  @Parameter(schema = @Schema(type = "string")) @PathVariable long id) {
        return reads.manualDetail(id);
    }

    @PostMapping("/home/hot-manuals")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'hot.create')")
    @Operation(summary = "新增手动热销草稿，排期必填")
    @ApiResponse(responseCode = "201", description = "返回新建 ID", useReturnTypeSchema = true)
    Created create(@Parameter(hidden = true) @RequestAttribute Actor actor,
                   @RequestHeader("Idempotency-Key")
                   @Pattern(regexp = "(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}") String key,
                   @Valid @RequestBody ManualConfig body) {
        return new Created(manage.create(actor, key, body.draft(false)));
    }

    @PutMapping("/home/hot-manuals/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'hot.edit')")
    @Operation(summary = "完整编辑未生效的手动热销配置")
    void edit(@Parameter(hidden = true) @RequestAttribute Actor actor,
              @Parameter(schema = @Schema(type = "string")) @PathVariable long id,
              @Valid @RequestBody ManualConfig body) {
        var draft = body.draft(true);
        manage.edit(actor, id, body.version(), draft);
    }

    @PutMapping("/home/hot-manuals/{id}/visibility")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'hot.visibility')")
    @Operation(summary = "生效或下线手动热销配置；生效前复核商品、排期与排位冲突")
    void visibility(@Parameter(hidden = true) @RequestAttribute Actor actor,
                    @Parameter(schema = @Schema(type = "string")) @PathVariable long id,
                    @Valid @RequestBody Visibility body) {
        manage.visibility(actor, id, body.version(), body.enabled());
    }

    @DeleteMapping("/home/hot-manuals/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'hot.delete')")
    @Operation(summary = "逻辑删除未生效的手动热销配置")
    void delete(@Parameter(hidden = true) @RequestAttribute Actor actor,
                @Parameter(schema = @Schema(type = "string")) @PathVariable long id,
                @RequestParam @Positive long version) {
        manage.delete(actor, id, version);
    }

    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/home/targets/categories")
    @PreAuthorize("@bannerAccess.allowed(#actor, 'hot.create', 'hot.edit')")
    @Operation(summary = "小程序当前可见品类")
    List<HomeHotReads.Option> categories(@Parameter(hidden = true) @RequestAttribute Actor actor) {
        return reads.categories();
    }

    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/home/targets/listings")
    @PreAuthorize("@bannerAccess.allowed(#actor, 'hot.create', 'hot.edit')")
    @Operation(summary = "按品类及关键词选择公开可购买货架")
    PageResponse<PublishedListing> listings(@Parameter(hidden = true) @RequestAttribute Actor actor,
                                            @RequestParam @NotBlank @Size(max = 64) String categoryCode,
                                            @RequestParam(required = false) @Size(max = 100) String keyword,
                                            @RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        return reads.listings(categoryCode, keyword, page, size);
    }
}
