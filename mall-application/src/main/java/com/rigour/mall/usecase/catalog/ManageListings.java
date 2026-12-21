package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.SaleError;
import com.rigour.mall.catalog.api.ListingCatalog;
import com.rigour.mall.catalog.api.dto.Actions;
import com.rigour.mall.catalog.api.dto.Edit;
import com.rigour.mall.catalog.api.dto.Saved;
import com.rigour.mall.catalog.api.dto.StatusChange;
import com.rigour.mall.catalog.api.enums.ListingDuplicateStrategy;
import com.rigour.mall.catalog.api.enums.ListingImportMode;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.integration.cos.CosObjectStorage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ManageListings {
    public static final String PAGE = "onSale";
    private static final String CREATE = "onSale.create";
    private static final String IMPORT = "onSale.import";
    private static final String EDIT = "onSale.edit";
    private static final String STATUS = "onSale.status";
    private static final String DELETE = "onSale.delete";

    private final ListingCatalog catalog;
    private final StaffPlatform staff;
    private final CosObjectStorage storage;

    public ManageListings(ListingCatalog catalog, StaffPlatform staff, CosObjectStorage storage) {
        this.catalog = catalog;
        this.staff = staff;
        this.storage = storage;
    }

    public Actions actions(Actor actor) {
        requireAll(actor, PAGE);
        var permissions = actor.access().permissions();
        return new Actions(permissions.get(EDIT) == Scope.ALL, permissions.get(STATUS) == Scope.ALL,
                permissions.get(DELETE) == Scope.ALL);
    }

    /** 新增在售与促销编辑共用选品数据。只读、单独编辑货架或单独查看促销均不可取数。 */
    public void requireSaleableOptions(Actor actor) {
        requireAll(actor, PAGE);
        if (actor.access().permissions().get(CREATE) != Scope.ALL) {
            requireAll(actor, "onSale.promotions");
            requireAll(actor, EDIT);
        }
    }

    /** 旧分页接口与新选品接口共用权限，促销选品还需买赠入口，避免只读角色换接口取得选品数据。 */
    public void requirePicker(Actor actor, boolean promotion) {
        if (promotion) {
            requireSaleableOptions(actor);
            requireAll(actor, "onSale.promotions");
        } else {
            requireCreate(actor);
        }
    }

    /** 促销编辑的只读选品权限不能用于新增货架。 */
    private void requireCreate(Actor actor) {
        requireAll(actor, PAGE);
        requireAll(actor, CREATE);
    }

    @Transactional
    public Saved create(Actor actor, Edit edit, String requestKey) {
        requireCreate(actor);
        if (edit.status() == ListingStatus.ON_SALE) {
            requireAll(actor, STATUS);
        }
        edit.imageFileKeys().forEach(this::verifyImage);
        var result = catalog.create(actor.access().id(), edit, requestKey);
        if (!result.replayed()) {
            staff.record(actor, "在售商品", "新增在售商品", result.result().saleProductNo(), true);
        }
        return result.result();
    }

    @Transactional
    public Saved update(Actor actor, String saleProductNo, long version, Edit edit, String requestKey) {
        requireAll(actor, PAGE);
        requireAll(actor, EDIT);
        boolean mayChangeStatus = actor.access().permissions().get(STATUS) == Scope.ALL;
        var result = catalog.update(actor.access().id(), saleProductNo, version, edit, mayChangeStatus, requestKey,
                this::verifyImage);
        if (!result.replayed()) {
            staff.record(actor, "在售商品", "编辑在售商品", result.result().saleProductNo(), true);
        }
        return result.result();
    }

    @Transactional
    public StatusChange changeStatus(
            Actor actor, String saleProductNo, long version, ListingStatus status, String requestKey) {
        Actions allowed = actions(actor);
        requireAll(actor, STATUS);
        var result = catalog.changeStatus(actor.access().id(), saleProductNo, version, status, allowed, requestKey);
        if (!result.replayed()) {
            String action = switch (status) {
                case PENDING -> "取消发布";
                case ON_SALE -> "发布";
                case OFF_SHELF -> "停售";
            };
            staff.record(actor, "在售商品", action, saleProductNo, true);
        }
        return result.result();
    }

    @Transactional
    public void delete(Actor actor, String saleProductNo, long version, String requestKey) {
        requireAll(actor, PAGE);
        requireAll(actor, DELETE);
        var result = catalog.delete(actor.access().id(), saleProductNo, version, requestKey);
        if (!result.replayed()) {
            staff.record(actor, "在售商品", "删除未发布货架", result.result().saleProductNo(), true);
        }
    }

    void requireImport(Actor actor, ListingImportMode mode, ListingDuplicateStrategy duplicateStrategy) {
        requireAll(actor, PAGE);
        requireAll(actor, CREATE);
        requireAll(actor, IMPORT);
        if (mode == ListingImportMode.CREATE_OR_UPDATE && duplicateStrategy == ListingDuplicateStrategy.OVERWRITE) {
            requireAll(actor, EDIT);
        }
    }

    /** 新增、编辑和导入共用效果图校验。对外只提示可操作的修复办法。 */
    void verifyImage(String key) {
        try {
            storage.requirePublicImageReference(key);
        } catch (BizException invalid) {
            throw switch (invalid.errorCode()) {
                case INVALID_PARAMETER -> SaleError.LISTING_IMAGE_INVALID.field("imageFileKeys");
                case OBJECT_STORAGE_UNAVAILABLE -> SaleError.LISTING_IMAGE_SERVICE_UNAVAILABLE.exception(invalid);
                default -> invalid;
            };
        }
    }

    void requireImageUpload(Actor actor) {
        requireAll(actor, PAGE);
        var permissions = actor.access().permissions();
        if (permissions.get(CREATE) != Scope.ALL && permissions.get(EDIT) != Scope.ALL) {
            throw SaleError.LISTING_UPLOAD_FORBIDDEN.exception();
        }
    }

    private static void requireAll(Actor actor, String permission) {
        // 小程序渠道为全局资源，不能使用个人或仓库范围操作全局货架。
        if (actor.access().permissions().get(permission) != Scope.ALL) {
            throw SaleError.LISTING_SCOPE_FORBIDDEN.exception();
        }
    }
}
