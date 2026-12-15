package com.rigour.mall.web.admin;

import com.rigour.mall.config.RedisTokenService;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.supply.api.WarehouseDirectory;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.SessionView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端统一 JSON 登录、退出与当前身份查询接口（基于 Redis Bearer Token）。
 */
@Tag(name = "后台认证", description = "员工 JSON 登录、退出与当前授权菜单查询")
@RestController
@RequestMapping("/api/admin/v1/auth")
public class AdminAuthController {
    public record LoginRequest(
            @NotBlank(message = "登录账号不能为空") @Size(max = 80) String username,
            @NotBlank(message = "登录密码不能为空") @Size(max = 128) String password) {}

    public record LoginResponse(
            String accessToken,
            String tokenType,
            long expiresIn,
            SessionView user) {}

    private final StaffPlatform staff;
    private final WarehouseDirectory warehouses;
    private final PasswordEncoder passwordEncoder;
    private final RedisTokenService tokenService;

    public AdminAuthController(
            StaffPlatform staff,
            WarehouseDirectory warehouses,
            PasswordEncoder passwordEncoder,
            RedisTokenService tokenService) {
        this.staff = staff;
        this.warehouses = warehouses;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
    }

    @Operation(summary = "员工账号密码登录", description = "校验账号密码并签发 Redis 托管的 Bearer Token")
    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpReq) {
        String ip = httpReq.getRemoteAddr();
        StaffPlatform.Credentials cred = staff.credentials(request.username());
        if (cred == null || !cred.enabled()) {
            staff.loginResult(request.username(), ip, false);
            throw new BizException(ErrorCode.UNAUTHENTICATED, "账号或密码错误");
        }
        if (cred.locked()) {
            staff.loginResult(request.username(), ip, false);
            throw new BizException(ErrorCode.ACCOUNT_LOCKED, "登录失败次数过多，账号已暂时锁定");
        }
        if (!passwordEncoder.matches(request.password(), cred.passwordHash())) {
            staff.loginResult(request.username(), ip, false);
            throw new BizException(ErrorCode.UNAUTHENTICATED, "账号或密码错误");
        }
        staff.loginResult(cred.username(), ip, true);
        StaffPlatform.Access access = staff.access(cred.username());
        if (access == null) {
            throw new BizException(ErrorCode.UNAUTHENTICATED, "账号当前不可用");
        }
        RedisTokenService.IssuedToken issued =
                tokenService.issueAdminToken(cred.username(), access.epoch());
        return new LoginResponse(
                issued.accessToken(),
                issued.tokenType(),
                issued.expiresInSeconds(),
                staff.session(access, warehouses.mappedUnits(true)));
    }

    @Operation(summary = "查询当前登录员工与动态菜单")
    @GetMapping("/me")
    public SessionView me(@RequestAttribute("actor") Actor actor) {
        return staff.session(actor.access(), warehouses.mappedUnits(true));
    }

    @Operation(summary = "退出登录", description = "立即删除当前 Redis Bearer Token")
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(
            @RequestAttribute("actor") Actor actor,
            @RequestAttribute(name = "adminToken", required = false) String token) {
        tokenService.revokeAdminToken(token);
        staff.record(actor, "登录安全", "退出系统", "", true);
    }
}
