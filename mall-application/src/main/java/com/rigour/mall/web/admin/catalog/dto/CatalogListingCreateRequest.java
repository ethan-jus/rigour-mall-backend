package com.rigour.mall.web.admin.catalog.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.rigour.mall.catalog.api.dto.Edit;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 管理端新增在售商品货架的请求。
 *
 * @param productCode 商品主档编码，须与所选 SKU 同属有效商品。
 * @param skuCode 待绑定的 SKU 编码，同渠道只能绑定一条有效货架。
 * @param saleUnitMode 货架按单个或整箱销售的方式。
 * @param boxQty 每个售卖单位包含的基础件数。按单个销售时须为 1。
 * @param casePackQty 整箱实际包含的基础件数。可省略，按箱销售时与 boxQty 一致。
 * @param status 初始货架状态，省略时为待发布。有状态操作权限时可直接发布。
 * @param description 展示给买家的非空商品描述，最多 6000 字符。
 * @param imageFileKeys 按展示顺序提交的 1 至 10 个现有图片对象键，每个最多 512 字符。
 */
public record CatalogListingCreateRequest(
        @NotBlank(message = "请选择商品") @Size(max = 64, message = "商品编码不能超过 64 个字符")
        @Schema(description = "商品主档编码") String productCode,
        @NotBlank(message = "请选择商品规格") @Size(max = 64, message = "规格编码不能超过 64 个字符")
        @Schema(description = "销售 SKU 编码") String skuCode,
        @NotNull(message = "请选择售卖方式")
        @Schema(description = "售卖方式，SINGLE 按件、CASE 按箱") SaleUnitMode saleUnitMode,
        @NotNull(message = "请填写每个售卖单位的基础件数") @Min(value = 1, message = "每个售卖单位至少包含 1 件商品")
        @Schema(description = "每售卖单位所含基本件数，按件时为 1") Integer boxQty,
        @Min(value = 1, message = "整箱数量须为正整数")
        @Schema(description = "整箱实际包含的基础件数，按件销售时也保存；按箱时与 boxQty 一致") Integer casePackQty,
        @Schema(description = "初始货架状态，缺省为待发布") ListingStatus status,
        @NotBlank(message = "请填写商品描述") @Size(max = 6000, message = "商品描述不能超过 6000 个字符")
        @Schema(description = "商品描述") String description,
        @NotNull(message = "请提供商品图片列表") @Size(min = 1, max = 10, message = "请上传 1 至 10 张商品效果图")
        @Schema(description = "按展示顺序指定现有图片对象键")
        List<@NotBlank(message = "商品图片缺失，请重新上传")
                @Size(max = 512, message = "商品图片标识过长，请重新上传") String> imageFileKeys) {

    /** 只拒绝客户端指定服务端管理的主键或编号，保留原有扩展字段兼容性。 */
    @JsonAnySetter
    void rejectAssignedNumber(String field, Object value) {
        if ("id".equals(field) || "saleProductNo".equals(field)) {
            throw new IllegalArgumentException("货架编号由服务端生成，不能自行指定");
        }
    }

    /** @return 供商品域保存的货架资料。 */
    public Edit edit() {
        return new Edit(productCode, skuCode, saleUnitMode, boxQty, casePackQty, status, description, imageFileKeys);
    }
}
