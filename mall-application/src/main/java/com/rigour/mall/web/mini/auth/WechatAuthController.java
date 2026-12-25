package com.rigour.mall.web.mini.auth;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.identity.api.MemberAuth;
import com.rigour.mall.usecase.payment.WechatLoginService;
import com.rigour.mall.usecase.payment.WechatPhoneService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 小程序微信登录与手机号快速验证。code 仅一次性使用，不接收客户端传入的 openid。 */
@RestController
@RequestMapping("/api/mini/v1/auth")
@Tag(name = "小程序登录")
@ApiResponse(responseCode = "400", description = "授权凭证缺失或格式无效",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "403", description = "会员账号已被冻结",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "409", description = "会员身份、绑定或手机号归属冲突",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "502", description = "微信登录或手机号验证服务上游失败",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "503", description = "微信登录能力尚未开通",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
class WechatAuthController {
    private final WechatLoginService login;
    private final WechatPhoneService phone;

    WechatAuthController(WechatLoginService login, WechatPhoneService phone) {
        this.login = login;
        this.phone = phone;
    }

    record WechatLoginRequest(@NotBlank @Size(max = 128) String code) {}

    record WechatPhoneRequest(@NotBlank @Size(max = 128) String code) {}

    record WechatMemberView(long userId, String userNo, String displayName, String verifiedPhone,
                      LocalDateTime phoneVerifiedAt, String status, long version, boolean newlyCreated) {
        static WechatMemberView from(MemberAuth.WechatMember member) {
            return new WechatMemberView(member.userId(), member.userNo(), member.displayName(), member.verifiedPhone(),
                    member.phoneVerifiedAt(), member.status(), member.version(), member.created());
        }
    }

    record WechatLoginResponse(String accessToken, String tokenType, long expiresInSeconds, WechatMemberView member) {}

    record WechatPhoneResponse(String accessToken, String tokenType, long expiresInSeconds, WechatMemberView member,
                         boolean merged) {}

    @Operation(summary = "微信登录并绑定会员",
            description = "已核验手机号且展示名为空或默认名时，优先匹配启用俱乐部的负责人/店长姓名，否则补齐为“微信用户+手机号后四位”。")
    @ApiResponse(responseCode = "200", description = "登录成功")
    @PostMapping("/wechat")
    WechatLoginResponse wechat(@Valid @RequestBody WechatLoginRequest body) {
        var result = login.login(body.code());
        return new WechatLoginResponse(result.token().accessToken(), result.token().tokenType(),
                result.token().expiresInSeconds(), WechatMemberView.from(result.member()));
    }

    @Operation(summary = "微信手机号快速验证并核验会员手机号",
            description = "手机号已属于其他会员时按规则迁移当前微信绑定并签发该会员令牌；归属争议或冻结拒绝。"
                    + "核验成功后若展示名为空或默认名，优先匹配启用俱乐部的负责人/店长姓名，否则补齐为“微信用户+手机号后四位”。")
    @ApiResponse(responseCode = "200", description = "核验成功，返回轮换后的新令牌")
    @ApiResponse(responseCode = "401", description = "需要有效的小程序会员会话")
    @SecurityRequirement(name = "miniBearer")
    @PostMapping("/wechat/phone")
    WechatPhoneResponse phone(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @Valid @RequestBody WechatPhoneRequest body) {
        var result = phone.verifyPhone(buyer.userId(), buyer.appId(), buyer.openId(), body.code());
        return new WechatPhoneResponse(result.token().accessToken(), result.token().tokenType(),
                result.token().expiresInSeconds(), WechatMemberView.from(result.member()), result.merged());
    }
}
