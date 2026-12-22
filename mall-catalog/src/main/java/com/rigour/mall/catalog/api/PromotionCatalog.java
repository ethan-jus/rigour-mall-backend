package com.rigour.mall.catalog.api;

import com.rigour.mall.catalog.api.dto.Mutation;
import com.rigour.mall.catalog.api.promotion.PromotionDefaultEdit;
import com.rigour.mall.catalog.api.promotion.PromotionEdit;
import com.rigour.mall.catalog.api.promotion.PromotionFilters;
import com.rigour.mall.catalog.api.promotion.PromotionPage;
import com.rigour.mall.catalog.api.promotion.PromotionRule;
import com.rigour.mall.catalog.api.promotion.PromotionSaved;

/** 商品域促销配置的查询和写入边界。 */
public interface PromotionCatalog {
    /** 查询当前渠道的普通规则分页及默认赠品配置。 */
    PromotionPage list(PromotionFilters filters);

    /** 按业务编号读取普通或默认促销规则。 */
    PromotionRule detail(String ruleNo);

    /** 保存一条尚未生效的普通商品买赠规则。 */
    Mutation<PromotionSaved> create(long staffId, PromotionEdit edit, String requestKey);

    /** 按乐观锁版本保存普通买赠规则。改动已生效规则的授权取自全局管理在售促销规则按钮。 */
    Mutation<PromotionSaved> update(long staffId, String ruleNo, long version, PromotionEdit edit,
                                    boolean mayChangeStatus, String requestKey);

    /** 逻辑删除从未生效也没有历史引用的普通买赠规则。 */
    Mutation<PromotionSaved> delete(long staffId, String ruleNo, long version, String requestKey);

    /** 创建、编辑或关闭渠道默认满额赠，首次关闭且从未配置时返回空结果。 */
    Mutation<PromotionSaved> saveDefault(long staffId, long version, PromotionDefaultEdit edit,
                                         boolean mayChangeStatus, String requestKey);

    /** 生效或取消生效，成功时返回新规则状态和版本。 */
    Mutation<PromotionRule> changeStatus(long staffId, String ruleNo, long version, boolean active, String requestKey);
}
