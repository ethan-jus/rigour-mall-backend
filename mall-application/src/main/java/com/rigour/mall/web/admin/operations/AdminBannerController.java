package com.rigour.mall.web.admin.operations;

import com.rigour.mall.catalog.api.ListingCatalog.PublishedListing;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.operations.api.Banners;
import com.rigour.mall.usecase.operations.BannerFieldError;
import com.rigour.mall.usecase.operations.BannerReads;
import com.rigour.mall.usecase.operations.ManageBanners;
import com.rigour.mall.web.admin.operations.BannerRequests.Config;
import com.rigour.mall.web.admin.operations.BannerRequests.Interval;
import com.rigour.mall.web.admin.operations.BannerRequests.Position;
import com.rigour.mall.web.admin.operations.BannerRequests.Visibility;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/admin/v1")
@Tag(name = "首页 Banner 设置")
@ApiResponse(responseCode = "400", description = "参数或图片无效",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "401", description = "需有效员工会话",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "403", description = "缺少全局页面或操作权限",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "409", description = "版本、状态、相邻关系或重复请求冲突",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
public class AdminBannerController {
    @Schema(name = "BannerIntervalSetting")
    record Setting(@Schema(description = "轮播秒数，只允许 3 或 5") int intervalSeconds, long version) {}

    @Schema(name = "BannerCreated")
    record Created(@Schema(type = "string") String id) {}

    private final BannerReads reads;
    private final ManageBanners manage;
    private final Banners banners;

    AdminBannerController(BannerReads reads, ManageBanners manage, Banners banners) {
        this.reads = reads;
        this.manage = manage;
        this.banners = banners;
    }

    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/banners")
    @PreAuthorize("@bannerAccess.allowed(#actor)")
    @Operation(summary = "全局有序分页，包含全部未删除配置的统计及相邻记录版本")
    BannerReads.Page list(@Parameter(hidden = true) @RequestAttribute Actor actor,
                          @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return reads.page(page, size);
    }

    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/banners/{id}")
    @PreAuthorize("@bannerAccess.allowed(#actor)")
    @Operation(summary = "查看配置与正文，包含未生效的活动")
    BannerReads.AdminRow detail(@Parameter(hidden = true) @RequestAttribute Actor actor,
                                @Parameter(schema = @Schema(type = "string")) @PathVariable long id) {
        return reads.detail(id);
    }

    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/banners/targets/categories")
    @PreAuthorize("@bannerAccess.allowed(#actor, 'create', 'edit')")
    @Operation(summary = "小程序当前可见品类")
    List<BannerReads.Option> categories(@Parameter(hidden = true) @RequestAttribute Actor actor) {
        return reads.categories();
    }

    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/banners/targets/listings")
    @PreAuthorize("@bannerAccess.allowed(#actor, 'create', 'edit')")
    @Operation(summary = "按品类及关键词选择公开可购买货架")
    PageResponse<PublishedListing> listings(@Parameter(hidden = true) @RequestAttribute Actor actor,
                                            @RequestParam @NotBlank @Size(max = 64) String categoryCode,
                                            @RequestParam(required = false) @Size(max = 100) String keyword,
                                            @RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        return reads.listings(categoryCode, keyword, page, size);
    }

    @PostMapping(value = "/banners", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'create')")
    @Operation(summary = "追加待上架活动。config 为 application/json，image 为单张图片，最多 8 MiB、3200 万像素")
    @ApiResponse(responseCode = "201", description = "返回新建 ID", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "413", description = "图片超限",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "502", description = "公桶上传失败",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "503", description = "存储暂不可用",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    Created create(@Parameter(hidden = true) @RequestAttribute Actor actor, HttpServletRequest request,
                   @RequestHeader("Idempotency-Key")
                   @Pattern(regexp = "(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}") String key,
                   @Valid @RequestPart Config config, @RequestPart MultipartFile image) {
        checkParts(request);
        return new Created(manage.create(actor, key, config.draft(false), image));
    }

    @PutMapping(value = "/banners/{id}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'edit')")
    @Operation(summary = "完整编辑未上架活动。config 携带版本，省略 image 保留原图")
    void edit(@Parameter(hidden = true) @RequestAttribute Actor actor, HttpServletRequest request,
              @Parameter(schema = @Schema(type = "string")) @PathVariable long id,
              @Valid @RequestPart Config config,
              @RequestPart(required = false) MultipartFile image) {
        checkParts(request);
        var draft = config.draft(true);
        manage.edit(actor, id, config.version(), draft, image);
    }

    @PutMapping("/banners/{id}/visibility")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'visibility')")
    @Operation(summary = "上架前重验活动和目标，或人工下架")
    void visibility(@Parameter(hidden = true) @RequestAttribute Actor actor,
                    @Parameter(schema = @Schema(type = "string")) @PathVariable long id,
                    @Valid @RequestBody Visibility body) {
        manage.visibility(actor, id, body.version(), body.enabled());
    }

    @PutMapping("/banners/{id}/position")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'reorder')")
    @Operation(summary = "交换全局相邻两条记录，双方版本均须匹配")
    void move(@Parameter(hidden = true) @RequestAttribute Actor actor,
              @Parameter(schema = @Schema(type = "string")) @PathVariable long id,
              @Valid @RequestBody Position body) {
        manage.move(actor, id, body.version(), body.direction(), Long.parseLong(body.neighborId()),
                body.neighborVersion());
    }

    @DeleteMapping("/banners/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'delete')")
    @Operation(summary = "逻辑删除待上架或已下架记录")
    void delete(@Parameter(hidden = true) @RequestAttribute Actor actor,
                @Parameter(schema = @Schema(type = "string")) @PathVariable long id,
                @RequestParam @Positive long version) {
        manage.delete(actor, id, version);
    }

    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/home/banner-interval")
    @PreAuthorize("@bannerAccess.allowed(#actor)")
    @Operation(summary = "获取全局间隔和配置版本，缺省 5 秒")
    Setting interval(@Parameter(hidden = true) @RequestAttribute Actor actor) {
        var value = banners.setting();
        return new Setting(value.intervalSeconds(), value.version());
    }

    @PutMapping("/home/banner-interval")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'interval')")
    @Operation(summary = "只修改轮播间隔，允许 3 秒或 5 秒")
    void interval(@Parameter(hidden = true) @RequestAttribute Actor actor, @Valid @RequestBody Interval body) {
        manage.interval(actor, body.version(), body.intervalSeconds());
    }

    private static void checkParts(HttpServletRequest request) {
        try {
            var names = new HashSet<String>();
            for (var part : request.getParts()) {
                if (!Set.of("config", "image").contains(part.getName()) || !names.add(part.getName())) {
                    throw new BannerFieldError("image", "只允许一份配置及一张图片");
                }
            }
        } catch (IOException | ServletException ex) {
            throw new BannerFieldError("image", "表单读取失败");
        }
    }
}
