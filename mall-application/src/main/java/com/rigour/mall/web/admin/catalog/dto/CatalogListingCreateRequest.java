package com.rigour.mall.web.admin.catalog.dto;

import com.rigour.mall.catalog.api.dto.Edit;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.catalog.api.enums.SaleUnitMode;
import com.rigour.mall.web.BusinessForm;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** 管理端新增在售商品货架的请求。 */
public final class CatalogListingCreateRequest extends BusinessForm {
    @NotBlank(message = "请选择商品") @Size(max = 64, message = "商品编码不能超过 64 个字符")
    @Schema(description = "商品主档编码") public String productCode;
    @NotBlank(message = "请选择商品规格") @Size(max = 64, message = "规格编码不能超过 64 个字符")
    @Schema(description = "销售 SKU 编码") public String skuCode;
    @NotNull(message = "请选择售卖方式")
    @Schema(description = "售卖方式，SINGLE 按件、CASE 按箱") public SaleUnitMode saleUnitMode;
    @NotNull(message = "请填写每个售卖单位的基础件数") @Min(value = 1, message = "每个售卖单位至少包含 1 件商品")
    @Schema(description = "每售卖单位所含基本件数，按件时为 1") public Integer boxQty;
    @Min(value = 1, message = "整箱数量须为正整数")
    @Schema(description = "整箱实际包含的基础件数，按件销售时也保存；按箱时与 boxQty 一致") public Integer casePackQty;
    @Schema(description = "初始货架状态，缺省为待发布") public ListingStatus status;
    @NotBlank(message = "请填写商品描述") @Size(max = 6000, message = "商品描述不能超过 6000 个字符")
    @Schema(description = "商品描述") public String description;
    @NotNull(message = "请提供商品图片列表") @Size(min = 1, max = 10, message = "请上传 1 至 10 张商品效果图")
    @Schema(description = "按展示顺序指定现有图片对象键")
    public List<@NotBlank(message = "商品图片缺失，请重新上传")
            @Size(max = 512, message = "商品图片标识过长，请重新上传") String> imageFileKeys;

    /** 保留原有扩展字段，禁止手工提交服务端分配的主键或业务编号。 */
    @Override
    protected boolean acceptsExtra(String name) {
        return !"id".equals(name) && !"saleProductNo".equals(name);
    }

    public Edit edit() {
        return new Edit(productCode, skuCode, saleUnitMode, boxQty, casePackQty, status, description, imageFileKeys);
    }
}
