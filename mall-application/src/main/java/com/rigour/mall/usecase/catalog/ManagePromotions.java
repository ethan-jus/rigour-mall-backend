package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.PromotionCatalog;
import com.rigour.mall.catalog.api.promotion.PromotionDefaultEdit;
import com.rigour.mall.catalog.api.promotion.PromotionEdit;
import com.rigour.mall.catalog.api.promotion.PromotionFilters;
import com.rigour.mall.catalog.api.promotion.PromotionPage;
import com.rigour.mall.catalog.api.promotion.PromotionRule;
import com.rigour.mall.catalog.api.promotion.PromotionSaved;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 校验后台渠道权限并记录需要留存的促销操作审计。 */
@Service
public class ManagePromotions {
    public static final String EDIT = "onSale.edit";
    public static final String STATUS = "onSale.status";
    public static final String DELETE = "onSale.delete";
    private static final String PROMOTIONS = "onSale.promotions";
    private static final String CREATE = "onSale.create";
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
        authorize(actor, CREATE);
        var result = catalog.create(actor.access().id(), edit, key);
        if (!result.replayed()) {
            staff.record(actor, MODULE, "新增买赠规则", result.result().ruleNo(), true);
        }
        return result.result();
    }

    @Transactional
    public PromotionSaved update(Actor actor, String ruleNo, long version, PromotionEdit edit, String key) {
        authorize(actor, EDIT);
        var result = catalog.update(actor.access().id(), ruleNo, version, edit, mayChangeStatus(actor), key);
        if (!result.replayed()) {
            staff.record(actor, MODULE, "编辑买赠规则", result.result().ruleNo(), true);
        }
        return result.result();
    }

    @Transactional
    public void delete(Actor actor, String ruleNo, long version, String key) {
        authorize(actor, DELETE);
        var result = catalog.delete(actor.access().id(), ruleNo, version, key);
        if (!result.replayed()) {
            staff.record(actor, MODULE, "删除买赠规则", result.result().ruleNo(), true);
        }
    }

    @Transactional
    public PromotionSaved saveDefault(Actor actor, long version, PromotionDefaultEdit edit, String key) {
        authorize(actor, EDIT);
        var result = catalog.saveDefault(actor.access().id(), version, edit, mayChangeStatus(actor), key);
        if (!result.replayed() && result.result() != null) {
            staff.record(actor, MODULE, edit.enabled() ? "保存默认满额赠" : "关闭默认满额赠",
                    result.result().ruleNo(), true);
        }
        return result.result();
    }

    @Transactional
    public PromotionRule changeStatus(Actor actor, String ruleNo, long version, boolean active, String key) {
        authorize(actor, STATUS);
        var result = catalog.changeStatus(actor.access().id(), ruleNo, version, active, key);
        if (!result.replayed()) {
            staff.record(actor, MODULE, active ? "生效买赠规则" : "取消生效买赠规则", result.result().ruleNo(), true);
        }
        return result.result();
    }

    private static boolean mayChangeStatus(Actor actor) {
        return actor.access().permissions().get(STATUS) == Scope.ALL;
    }

    private static void authorize(Actor actor, String operation) {
        requirePromotionAccess(actor);
        requireAll(actor, operation);
    }

    /** 查看或维护买赠都必须拥有全局在售页面和买赠入口权限，写入另查具体动作。 */
    private static void requirePromotionAccess(Actor actor) {
        requireAll(actor, ManageListings.PAGE);
        requireAll(actor, PROMOTIONS);
    }

    private static void requireAll(Actor actor, String permission) {
        if (actor.access().permissions().get(permission) != Scope.ALL) {
            throw BizException.forbidden("没有对全部买赠规则执行此操作的权限，请联系管理员授权");
        }
    }
}
