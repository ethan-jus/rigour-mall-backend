package com.rigour.mall.web.admin.catalog.dto;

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
 * 管理端编辑货架资料的请求。
 *
 * @param productCode 目标商品主档编码。换规格时与目标 SKU 一并提交，普通编辑可省略。
 * @param skuCode 目标 SKU 编码。仅从未发布且未被引用的待发布草稿可以换规格。
 * @param saleUnitMode 更新后的卖单个或卖整箱配置。
 * @param boxQty 更新后的每售卖单位基础件数，按单个销售时须为 1。
 * @param casePackQty 整箱实际包含的基础件数。可省略，按箱销售时与 boxQty 一致。
 * @param status 省略时保留原状态。修改状态须另有对应权限，并满足流转条件。
 * @param description 更新后的非空商品描述，最多 6000 字符。
 * @param imageFileKeys 完整的有序图集，最多 10 张。仅从未发布的无图草稿保存或原本无图的在售商品停售时可传空数组。
 * @param version 编辑前取得的货架乐观锁版本，用于防止覆盖其他更新。
 */
public record CatalogListingUpdateRequest(
        @Size(max = 64, message = "商品编码不能超过 64 个字符")
        @Schema(description = "商品主档编码，换规格时与目标 SKU 一并提交") String productCode,
        @Size(max = 64, message = "规格编码不能超过 64 个字符") @Schema(description = "SKU 编码，仅支持 CHANGE_SKU 的草稿可换规格") String skuCode,
        @NotNull(message = "请选择售卖方式")
        @Schema(description = "售卖方式，SINGLE 按件、CASE 按箱") SaleUnitMode saleUnitMode,
        @NotNull(message = "请填写每个售卖单位的基础件数") @Min(value = 1, message = "每个售卖单位至少包含 1 件商品")
        @Schema(description = "每售卖单位所含基本件数，按件时为 1") Integer boxQty,
        @Min(value = 1, message = "整箱数量须为正整数")
        @Schema(description = "整箱实际包含的基础件数，按件销售时也保存；按箱时与 boxQty 一致") Integer casePackQty,
        @Schema(description = "可选的目标状态。修改状态须另有状态变更权限并满足流转条件。") ListingStatus status,
        @NotBlank(message = "请填写商品描述") @Size(max = 6000, message = "商品描述不能超过 6000 个字符")
        @Schema(description = "商品描述") String description,
        @NotNull(message = "请提供商品图片列表") @Size(max = 10, message = "商品效果图不能超过 10 张")
        @Schema(description = "有序图片对象键，仅从未发布的无图草稿保持待发布或原本无图的在售商品停售时可为空数组")
        List<@NotBlank(message = "商品图片缺失，请重新上传")
                @Size(max = 512, message = "商品图片标识过长，请重新上传") String> imageFileKeys,
        @NotNull(message = "缺少版本信息，请刷新后重试") @Min(value = 1, message = "版本信息无效，请刷新后重试")
        @Schema(description = "最近查询得到的乐观锁版本") Long version) {

    /** @return 供商品域保存的货架资料。 */
    public Edit edit() {
        return new Edit(productCode, skuCode, saleUnitMode, boxQty, casePackQty, status, description, imageFileKeys);
    }
}
