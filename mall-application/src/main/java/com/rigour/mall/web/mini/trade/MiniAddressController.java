package com.rigour.mall.web.mini.trade;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.customer.api.PersonalAddresses;
import com.rigour.mall.customer.api.PersonalAddresses.Details;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.usecase.trade.checkout.MiniCheckoutSubjects;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 仅维护本人地址，俱乐部地址由原查询提供，只读。 */
@RestController
@RequestMapping("/api/mini/v1/addresses")
@Tag(name = "小程序收货地址")
@SecurityRequirement(name = "miniBearer")
@ApiResponse(responseCode = "400", description = "地址字段、区划组合、编号或版本格式无效",
        content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "401", description = "会员未登录或会话过期",
        content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "403", description = "会员未核验手机号",
        content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
class MiniAddressController {
    private final MiniCheckoutSubjects subjects;
    private final PersonalAddresses addresses;

    MiniAddressController(MiniCheckoutSubjects subjects, PersonalAddresses addresses) {
        this.subjects = subjects;
        this.addresses = addresses;
    }

    record SavedAddress(@Schema(description = "个人收货地址 ID，原样传给报价和下单接口。", example = "12001") String addressId,
                        @Schema(description = "最新版本号，修改和删除时原样回传。", example = "1") String version) {}

    record CreatePersonalAddress(
            @Schema(description = "收货人姓名。", example = "小林")
            @NotBlank(message = "请填写必填项")
            @Size(max = 80, message = "收货人姓名最多 80 字") String receiverName,
            @Schema(description = "收货手机号，11 位数字。", example = "13800000001")
            @NotBlank(message = "请填写必填项")
            @Pattern(regexp = "^1[3-9][0-9]{9}$", message = "请输入 11 位收货手机号") String receiverPhone,
            @Schema(description = "省级区划码。", example = "410000")
            @NotBlank(message = "请填写必填项")
            @Pattern(regexp = "^[0-9]{1,12}$", message = "请填写正确的区划码") String provinceCode,
            @Schema(description = "市级区划码。", example = "410300")
            @NotBlank(message = "请填写必填项")
            @Pattern(regexp = "^[0-9]{1,12}$", message = "请填写正确的区划码") String cityCode,
            @Schema(description = "区县级区划码。", example = "410311")
            @NotBlank(message = "请填写必填项")
            @Pattern(regexp = "^[0-9]{1,12}$", message = "请填写正确的区划码") String districtCode,
            @Schema(description = "详细地址，含门牌号。", example = "示例路 1 号")
            @NotBlank(message = "请填写必填项")
            @Size(max = 255, message = "详细地址最多 255 字") String detailAddress) {
        @Override
        public String toString() {
            return "收货资料已隐藏";
        }
    }

    record ChangePersonalAddress(
            @Schema(description = "最近获取的个人地址版本号。", example = "1")
            @NotBlank(message = "请传入地址版本号")
            @Pattern(regexp = "^[1-9][0-9]{0,18}$", message = "地址版本号无效") String version,
            @Schema(description = "新收货人姓名。", example = "小陈")
            @Size(max = 80, message = "收货人姓名最多 80 字") String receiverName,
            @Schema(description = "新收货手机号，不修改时省略，不能回传脱敏值。", example = "13800000002")
            @Pattern(regexp = "^1[3-9][0-9]{9}$", message = "请输入 11 位收货手机号") String receiverPhone,
            @Schema(description = "省级区划码。", example = "410000")
            @Pattern(regexp = "^[0-9]{1,12}$", message = "请填写正确的区划码") String provinceCode,
            @Schema(description = "市级区划码。", example = "410300")
            @Pattern(regexp = "^[0-9]{1,12}$", message = "请填写正确的区划码") String cityCode,
            @Schema(description = "区县级区划码。", example = "410311")
            @Pattern(regexp = "^[0-9]{1,12}$", message = "请填写正确的区划码") String districtCode,
            @Schema(description = "新详细地址。", example = "示例路 2 号")
            @Size(max = 255, message = "详细地址最多 255 字") String detailAddress) {
        @Override
        public String toString() {
            return "收货资料已隐藏";
        }
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "新增本人收货地址", description = "保存到当前会员地址簿，返回可直接选用的地址 ID。列表使用 GET /api/mini/v1/trade/order-address-options。")
    @ApiResponse(responseCode = "201", description = "已创建个人地址")
    SavedAddress create(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @Valid @RequestBody CreatePersonalAddress body) {
        subjects.verifyMember(buyer.userId());
        long id = addresses.create(buyer.userId(), new Details(body.receiverName(), body.receiverPhone(),
                body.provinceCode(), body.cityCode(), body.districtCode(), body.detailAddress()));
        return new SavedAddress(Long.toString(id), "1");
    }

    @PatchMapping("/{addressId}")
    @Operation(summary = "修改本人收货地址", description = "仅限 editable 为 true 的个人地址。除版本外至少传一个变更字段，省略或 null 保留原值。修改后须重新报价。")
    @ApiResponse(responseCode = "200", description = "已修改，返回地址 ID 和新版本")
    @ApiResponse(responseCode = "404", description = "不是本人的有效个人地址",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "地址已变更，请刷新后重试",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    SavedAddress update(@AuthenticationPrincipal MiniBuyerPrincipal buyer,
                        @Parameter(description = "个人地址 ID。", example = "12001", schema = @Schema(pattern = "^[1-9][0-9]{0,18}$"))
                        @PathVariable String addressId,
                        @Valid @RequestBody ChangePersonalAddress body) {
        subjects.verifyMember(buyer.userId());
        if (body.receiverName() == null && body.receiverPhone() == null && body.provinceCode() == null
                && body.cityCode() == null && body.districtCode() == null && body.detailAddress() == null) {
            throw BizException.badRequest("请至少修改一项收货信息");
        }
        long next = addresses.update(buyer.userId(), addressId(addressId), version(body.version()),
                new Details(body.receiverName(), body.receiverPhone(), body.provinceCode(),
                        body.cityCode(), body.districtCode(), body.detailAddress()));
        return new SavedAddress(addressId, Long.toString(next));
    }

    @DeleteMapping("/{addressId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "删除本人收货地址", description = "仅限 editable 为 true 的个人地址。移出地址簿，不影响历史订单和俱乐部档案。")
    @ApiResponse(responseCode = "204", description = "已删除，无响应体")
    @ApiResponse(responseCode = "404", description = "不是本人的有效个人地址",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "地址已变更，请刷新后重试",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    void delete(@AuthenticationPrincipal MiniBuyerPrincipal buyer,
                @Parameter(description = "个人地址 ID。", example = "12001", schema = @Schema(pattern = "^[1-9][0-9]{0,18}$"))
                @PathVariable String addressId,
                @Parameter(description = "个人地址版本号。", example = "1", schema = @Schema(pattern = "^[1-9][0-9]{0,18}$"))
                @RequestParam String version) {
        subjects.verifyMember(buyer.userId());
        addresses.delete(buyer.userId(), addressId(addressId), version(version));
    }

    private static long addressId(String id) {
        return TradeRequestIds.positive(id, "addressId", TradeError.ADDRESS_ID_INVALID);
    }

    private static long version(String value) {
        if (value.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException overflow) {
                // 19 位数字仍可能超过 long 的最大值。
            }
        }
        throw BizException.badRequest("version", "地址版本号无效，请刷新后重试");
    }
}
