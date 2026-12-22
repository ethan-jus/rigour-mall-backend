package com.rigour.mall.web.mini.auth;

import com.rigour.mall.identity.api.MemberAuth;
import com.rigour.mall.usecase.payment.WechatLoginService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 小程序微信登录。code 仅一次性使用，不接收客户端传入的 openid。 */
@RestController
@RequestMapping("/api/mini/v1/auth")
@Tag(name = "小程序登录")
@ApiResponse(responseCode = "400", description = "登录凭证缺失或格式无效",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "403", description = "会员账号已被冻结",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "409", description = "会员身份冲突",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "502", description = "微信登录服务上游失败",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "503", description = "微信登录能力尚未开通",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
class WechatAuthController {
    private final WechatLoginService login;

    WechatAuthController(WechatLoginService login) {
        this.login = login;
    }

    record LoginRequest(@NotBlank @Size(max = 128) String code) {}

    record MemberView(long userId, String userNo, String displayName, String verifiedPhone, String status,
                      long version, boolean newlyCreated) {
        static MemberView from(MemberAuth.WechatMember member) {
            return new MemberView(member.userId(), member.userNo(), member.displayName(), member.verifiedPhone(),
                    member.status(), member.version(), member.created());
        }
    }

    record LoginResponse(String accessToken, String tokenType, long expiresInSeconds, MemberView member) {}

    @Operation(summary = "微信登录并绑定会员")
    @ApiResponse(responseCode = "200", description = "登录成功")
    @PostMapping("/wechat")
    LoginResponse wechat(@Valid @RequestBody LoginRequest body) {
        var result = login.login(body.code());
        return new LoginResponse(result.token().accessToken(), result.token().tokenType(),
                result.token().expiresInSeconds(), MemberView.from(result.member()));
    }
}
