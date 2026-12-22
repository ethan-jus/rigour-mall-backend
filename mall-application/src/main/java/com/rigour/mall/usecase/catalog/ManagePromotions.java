package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.SaleError;
import com.rigour.mall.catalog.api.PromotionCatalog;
import com.rigour.mall.catalog.api.promotion.PromotionDefaultEdit;
import com.rigour.mall.catalog.api.promotion.PromotionEdit;
import com.rigour.mall.catalog.api.promotion.PromotionFilters;
import com.rigour.mall.catalog.api.promotion.PromotionPage;
import com.rigour.mall.catalog.api.promotion.PromotionRule;
import com.rigour.mall.catalog.api.promotion.PromotionSaved;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 校验后台渠道权限并记录需要留存的促销操作审计。 */
@Service
public class ManagePromotions {
    private static final String PROMOTIONS = "onSale.promotions";
    private static final String MODULE = "买赠促销";

    private final PromotionCatalog catalog;
    private final StaffPlatform staff;

    ManagePromotions(PromotionCatalog catalog, StaffPlatform staff) {
        this.catalog = catalog;
        this.staff = staff;
    }

    public PromotionPage list(Actor actor, PromotionFilters filters) {
        requirePromotionAccess(actor);
        return catalog.list(filters);
    }

    public PromotionRule detail(Actor actor, String ruleNo) {
        requirePromotionAccess(actor);
        return catalog.detail(ruleNo);
    }

    @Transactional
    public PromotionSaved create(Actor actor, PromotionEdit edit, String key) {
        requirePromotionAccess(actor);
        var result = catalog.create(actor.access().id(), edit, key);
        if (!result.replayed()) {
            staff.record(actor, MODULE, "新增买赠规则", result.result().ruleNo(), true);
        }
        return result.result();
    }

    @Transactional
    public PromotionSaved update(Actor actor, String ruleNo, long version, PromotionEdit edit, String key) {
        requirePromotionAccess(actor);
        var result = catalog.update(actor.access().id(), ruleNo, version, edit, mayChangeStatus(actor), key);
        if (!result.replayed()) {
            staff.record(actor, MODULE, "编辑买赠规则", result.result().ruleNo(), true);
        }
        return result.result();
    }

    @Transactional
    public void delete(Actor actor, String ruleNo, long version, String key) {
        requirePromotionAccess(actor);
        var result = catalog.delete(actor.access().id(), ruleNo, version, key);
        if (!result.replayed()) {
            staff.record(actor, MODULE, "删除买赠规则", result.result().ruleNo(), true);
        }
    }

    @Transactional
    public PromotionSaved saveDefault(Actor actor, long version, PromotionDefaultEdit edit, String key) {
        requirePromotionAccess(actor);
        var result = catalog.saveDefault(actor.access().id(), version, edit, mayChangeStatus(actor), key);
        if (!result.replayed() && result.result() != null) {
            staff.record(actor, MODULE, edit.enabled() ? "保存默认满额赠" : "关闭默认满额赠",
                    result.result().ruleNo(), true);
        }
        return result.result();
    }

    @Transactional
    public PromotionRule changeStatus(Actor actor, String ruleNo, long version, boolean active, String key) {
        requirePromotionAccess(actor);
        var result = catalog.changeStatus(actor.access().id(), ruleNo, version, active, key);
        if (!result.replayed()) {
            staff.record(actor, MODULE, active ? "生效买赠规则" : "取消生效买赠规则", result.result().ruleNo(), true);
        }
        return result.result();
    }

    /** 生效权限来自促销按钮，不能借用货架上下架权限。 */
    private static boolean mayChangeStatus(Actor actor) {
        return actor.access().permissions().get(PROMOTIONS) == Scope.ALL;
    }

    /** 管理在售促销规则是独立按钮。页面与按钮均需全局范围，不授予任何货架操作。 */
    static void requirePromotionAccess(Actor actor) {
        if (actor.access().permissions().get(ManageListings.PAGE) != Scope.ALL || !mayChangeStatus(actor)) {
            throw SaleError.PROMOTION_SCOPE_FORBIDDEN.exception();
        }
    }
}
