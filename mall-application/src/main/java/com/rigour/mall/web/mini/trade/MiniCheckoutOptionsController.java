package com.rigour.mall.web.mini.trade;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.config.OrderRequestLogFilter;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.usecase.trade.checkout.MiniCheckoutSubjects;
import com.rigour.mall.usecase.trade.checkout.MiniOrderAddressOptions;
import com.rigour.mall.usecase.trade.checkout.MiniOrderClubOptions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 小程序确认订单页的采购俱乐部与收货地址选项。 */
@RestController
@RequestMapping("/api/mini/v1/trade")
@Tag(name = "小程序订单")
@SecurityRequirement(name = "miniBearer")
class MiniCheckoutOptionsController {
    private static final Logger LOG = LoggerFactory.getLogger(MiniCheckoutOptionsController.class);

    private final MiniCheckoutSubjects subjects;

    MiniCheckoutOptionsController(MiniCheckoutSubjects subjects) {
        this.subjects = subjects;
    }

    @GetMapping("/order-club-options")
    @Operation(operationId = "orderShopClubOptions", summary = "查询下单可选俱乐部",
            description = "返回当前会员的有效采购俱乐部。唯一项为默认，多项须选择，空列表时仅能个人现金购买。")
    @ApiResponse(responseCode = "200", description = "当前会员可选采购主体",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = MiniOrderClubOptions.class)))
    @ApiResponse(responseCode = "401", description = "会员未登录或会话失效")
    @ApiResponse(responseCode = "403", description = "会员未核验手机号")
    MiniOrderClubOptions clubs(@AuthenticationPrincipal MiniBuyerPrincipal buyer, HttpServletRequest request) {
        LOG.info("俱乐部选项入参 traceId={} 会员ID={}", MDC.get("orderTraceId"), buyer.userId());
        var result = subjects.clubs(buyer.userId());
        OrderRequestLogFilter.result(request, Map.of("选项数", result.items().size(), "必须选择", result.choiceRequired(),
                "有默认俱乐部", result.defaultClubId() != null));
        return result;
    }

    @GetMapping("/order-address-options")
    @Operation(operationId = "orderShopAddressOptions", summary = "查询采购主体收货地址",
            description = "仅返回所选俱乐部或本人可用地址。唯一俱乐部可省略，多俱乐部必须明确选择。联系电话脱敏。")
    @ApiResponse(responseCode = "200", description = "采购主体及有效地址",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = MiniOrderAddressOptions.class)))
    @ApiResponse(responseCode = "400", description = "俱乐部编号或主体选择无效")
    @ApiResponse(responseCode = "401", description = "会员未登录或会话失效")
    @ApiResponse(responseCode = "403", description = "会员未核验手机号")
    @ApiResponse(responseCode = "404", description = "俱乐部不存在或超出本人采购权限")
    MiniOrderAddressOptions addresses(@AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "可采购俱乐部ID，以十进制字符串传输。") @RequestParam(required = false) String clubId,
            HttpServletRequest request) {
        Long requested = parseClubId(clubId);
        LOG.info("地址选项入参 traceId={} 会员ID={} 请求俱乐部ID={}", MDC.get("orderTraceId"), buyer.userId(), requested);
        var result = subjects.addresses(buyer.userId(), requested);
        OrderRequestLogFilter.result(request, Map.of("选项数", result.items().size(), "俱乐部采购", result.clubId() != null));
        return result;
    }

    private static Long parseClubId(String clubId) {
        if (clubId == null) {
            return null;
        }
        try {
            if (!clubId.matches("[1-9][0-9]{0,18}")) {
                throw new NumberFormatException();
            }
            return Long.valueOf(clubId);
        } catch (NumberFormatException failure) {
            throw BizException.badRequest("俱乐部编号无效");
        }
    }
}
