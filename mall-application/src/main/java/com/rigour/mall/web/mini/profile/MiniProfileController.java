package com.rigour.mall.web.mini.profile;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.usecase.profile.MiniProfile;
import com.rigour.mall.usecase.profile.MiniProfiles;
import com.rigour.mall.usecase.profile.ProfileChanges;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/mini/v1/profile")
@Tag(name = "会员个人资料")
@SecurityRequirement(name = "miniBearer")
@ApiResponse(responseCode = "401", description = "请重新登录小程序",
        content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "503", description = "头像存储未配置",
        content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
class MiniProfileController {
    private final MiniProfiles profiles;

    MiniProfileController(MiniProfiles profiles) {
        this.profiles = profiles;
    }

    @GetMapping
    @Operation(summary = "查询本人资料", description = "仅返回本人已核验手机号与仍有采购权限的默认俱乐部。")
    @ApiResponse(responseCode = "200", description = "会员个人资料")
    MiniProfile get(@AuthenticationPrincipal MiniBuyerPrincipal buyer) {
        return profiles.get(buyer.userId());
    }

    @PatchMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "修改本人资料", description = "按字段修改，手机号须通过微信核验，头像单独上传。")
    @ApiResponse(responseCode = "204", description = "保存成功，无响应体")
    @ApiResponse(responseCode = "400", description = "资料格式无效",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "没有所选俱乐部的采购权限",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    void update(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @Valid @RequestBody ProfileChanges changes) {
        profiles.update(buyer.userId(), changes);
    }

    record AvatarLink(@Schema(description = "新头像临时访问链接。") String avatarUrl) {}

    @PostMapping(value = "/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "更换本人头像", description = "上传一张图片，成功后直接替换旧头像。")
    @ApiResponse(responseCode = "200", description = "头像已保存")
    @ApiResponse(responseCode = "400", description = "头像为空或图片格式不正确",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "413", description = "头像超过 8 MiB",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "502", description = "头像存储服务异常",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    AvatarLink avatar(@AuthenticationPrincipal MiniBuyerPrincipal buyer,
                      @Parameter(description = "头像图片，JPEG、PNG 或 WebP，最大 8 MiB。")
                      @Valid @RequestPart("file") MultipartFile file) {
        return new AvatarLink(profiles.replaceAvatar(buyer.userId(), file));
    }
}
