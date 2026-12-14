package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.promotion.PromotionFilters;
import com.rigour.mall.catalog.api.promotion.PromotionRuleStatus;
import com.rigour.mall.catalog.api.promotion.PromotionRuleType;
import com.rigour.mall.catalog.internal.model.PromotionLineInsert;
import com.rigour.mall.catalog.internal.model.PromotionLineRow;
import com.rigour.mall.catalog.internal.model.PromotionRequestRow;
import com.rigour.mall.catalog.internal.model.PromotionRuleRow;
import com.rigour.mall.catalog.internal.model.PromotionSkuRow;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 小程序渠道买赠规则、规格明细及写入幂等记录的数据访问。 */
@Mapper
interface CatalogPromotionMapper {
    List<PromotionRuleRow> list(@Param("filters") PromotionFilters filters, @Param("offset") long offset);

    long count(@Param("filters") PromotionFilters filters);

    long activeCount();

    PromotionRuleRow defaultRule();

    PromotionRuleRow detail(@Param("ruleNo") String ruleNo);

    PromotionRuleRow lockRule(@Param("ruleNo") String ruleNo);

    String alternateNumber(@Param("ruleNo") String ruleNo);

    List<PromotionLineRow> lines(@Param("ruleNos") List<String> ruleNos);

    PromotionSkuRow lockActiveSku(@Param("skuCode") String skuCode);

    int insertRule(@Param("id") long id, @Param("ruleNo") String ruleNo, @Param("type") PromotionRuleType type,
                   @Param("name") String name, @Param("minimum") BigDecimal minimum, @Param("actorId") long actorId);

    int updateRule(@Param("ruleNo") String ruleNo, @Param("version") long version, @Param("name") String name,
                   @Param("minimum") BigDecimal minimum, @Param("status") PromotionRuleStatus status,
                   @Param("activatedTime") LocalDateTime activatedTime, @Param("actorId") long actorId);

    int deleteRule(@Param("ruleNo") String ruleNo, @Param("version") long version, @Param("actorId") long actorId);

    int retireLines(@Param("ruleNo") String ruleNo, @Param("actorId") long actorId);

    int insertLine(PromotionLineInsert line);

    int claimRequest(@Param("id") long id, @Param("actorId") long actorId, @Param("action") String action,
                     @Param("requestKey") String requestKey, @Param("requestHash") String requestHash);

    PromotionRequestRow readRequest(@Param("actorId") long actorId, @Param("action") String action,
                                    @Param("requestKey") String requestKey);

    int completeRequest(@Param("actorId") long actorId, @Param("action") String action,
                        @Param("requestKey") String requestKey, @Param("resultJson") String resultJson);
}
