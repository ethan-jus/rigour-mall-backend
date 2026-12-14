package com.rigour.mall.web.admin.promotions.dto;

import com.rigour.mall.catalog.api.promotion.PromotionSaved;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 新增或保存规则成功后的客户端续写标记。
 *
 * @param ruleNo 促销规则业务编号。
 * @param version 新规则版本。
 */
public record PromotionSavedResponse(
        @Schema(description = "促销规则业务编号") String ruleNo,
        @Schema(description = "新规则版本") long version) {

    public static PromotionSavedResponse from(PromotionSaved result) {
        return new PromotionSavedResponse(result.ruleNo(), result.version());
    }
}
