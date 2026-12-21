package com.rigour.mall.web.admin.operations;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.operations.AnnouncementReads;
import com.rigour.mall.usecase.operations.ManageAnnouncements;
import com.rigour.mall.web.admin.operations.AnnouncementRequests.Config;
import com.rigour.mall.web.admin.operations.AnnouncementRequests.Visibility;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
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
@Tag(name = "首页公告设置")
@ApiResponse(responseCode = "400", description = "参数无效",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "401", description = "需有效员工会话",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "403", description = "缺少全局页面或操作权限",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "409", description = "版本、状态或重复请求冲突",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
public class AdminAnnouncementController {
    @Schema(name = "AnnouncementCreated")
    record Created(@Schema(type = "string") String id) {}

    private final AnnouncementReads reads;
    private final ManageAnnouncements manage;

    AdminAnnouncementController(AnnouncementReads reads, ManageAnnouncements manage) {
        this.reads = reads;
        this.manage = manage;
    }

    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/announcements")
    @PreAuthorize("@bannerAccess.allowed(#actor)")
    @Operation(summary = "按创建时间倒序分页，包含全部未删除公告的统计及最近展示边界")
    AnnouncementReads.Page list(@Parameter(hidden = true) @RequestAttribute Actor actor,
                                @RequestParam(defaultValue = "1") int page,
                                @RequestParam(defaultValue = "20") int size) {
        return reads.page(page, size);
    }

    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/announcements/{id}")
    @PreAuthorize("@bannerAccess.allowed(#actor)")
    @Operation(summary = "查看公告内容与正文")
    AnnouncementReads.AdminRow detail(@Parameter(hidden = true) @RequestAttribute Actor actor,
                                      @Parameter(schema = @Schema(type = "string")) @PathVariable long id) {
        return reads.detail(id);
    }

    @PostMapping("/announcements")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'notice.create')")
    @Operation(summary = "新增公告草稿，排期必填")
    @ApiResponse(responseCode = "201", description = "返回新建 ID", useReturnTypeSchema = true)
    Created create(@Parameter(hidden = true) @RequestAttribute Actor actor,
                   @RequestHeader("Idempotency-Key")
                   @Pattern(regexp = "(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}") String key,
                   @Valid @RequestBody Config body) {
        return new Created(manage.create(actor, key, body.draft(false)));
    }

    @PutMapping("/announcements/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'notice.edit')")
    @Operation(summary = "完整编辑公告；已发布或已下线的公告保存后自动回到草稿，需重新发布")
    void edit(@Parameter(hidden = true) @RequestAttribute Actor actor,
              @Parameter(schema = @Schema(type = "string")) @PathVariable long id,
              @Valid @RequestBody Config body) {
        var draft = body.draft(true);
        manage.edit(actor, id, body.version(), draft);
    }

    @PutMapping("/announcements/{id}/visibility")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'notice.visibility')")
    @Operation(summary = "发布或下线公告；已发布须先下线才能再次发布或删除")
    void visibility(@Parameter(hidden = true) @RequestAttribute Actor actor,
                    @Parameter(schema = @Schema(type = "string")) @PathVariable long id,
                    @Valid @RequestBody Visibility body) {
        manage.visibility(actor, id, body.version(), body.enabled());
    }

    @DeleteMapping("/announcements/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@bannerAccess.allowed(#actor, 'notice.delete')")
    @Operation(summary = "逻辑删除草稿或已下线公告")
    void delete(@Parameter(hidden = true) @RequestAttribute Actor actor,
                @Parameter(schema = @Schema(type = "string")) @PathVariable long id,
                @RequestParam @Positive long version) {
        manage.delete(actor, id, version);
    }
}
