package com.rigour.mall.usecase.supply;

import com.rigour.mall.catalog.api.SkuDirectory;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.EvidenceStore;
import com.rigour.mall.supply.api.StockPlans;
import com.rigour.mall.supply.api.StockPlans.Access;
import com.rigour.mall.supply.api.StockPlans.Application;
import com.rigour.mall.supply.api.StockPlans.Demand;
import com.rigour.mall.supply.api.StockPlans.Detail;
import com.rigour.mall.supply.api.WarehouseDirectory;
import com.rigour.mall.supply.api.WarehouseDirectory.Option;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.rigour.mall.usecase.supply.SupplyAccess.optionalUnits;
import static com.rigour.mall.usecase.supply.SupplyAccess.units;

@Service
public class StockPlanWorkflow {
    public record Input(long skuId, String unitMode, int inputQty, Integer packQty, LocalDate expectedOn,
                        Long receivingWarehouseId) {}

    public record Form(boolean submit, String planMonth, long warehouseId, String deliveryAddress,
                       String remark, List<Input> items) {}

    private static final Set<Long> NONE = Set.of();
    private final StockPlans plans;
    private final WarehouseDirectory warehouses;
    private final SkuDirectory catalog;
    private final EvidenceStore evidence;
    private final StaffPlatform staff;

    public StockPlanWorkflow(StockPlans plans, WarehouseDirectory warehouses, SkuDirectory catalog,
                             EvidenceStore evidence, StaffPlatform staff) {
        this.plans = plans;
        this.warehouses = warehouses;
        this.catalog = catalog;
        this.evidence = evidence;
        this.staff = staff;
    }

    // 仅有菜单授权时不返回业务数据。采购按实际收货仓看批准行，销售只能查看本人提交的单据。
    private static Access readScope(Actor actor, boolean arrivals) {
        var user = actor.access();
        // 跨页只返回入口，不把另一页的可见范围并入当前查询。
        var ship = optionalUnits(actor, "stockPlans", "stockPlans.purchase", "arrivals", "arrivals.ship");
        var receive = optionalUnits(actor, "arrivals", "arrivals.receive");
        if (arrivals) {
            return new Access(user.id(), user.name(), NONE, NONE, NONE, NONE, ship,
                    units(actor, "arrivals"), receive, NONE,
                    optionalUnits(actor, "stockPlans", "stockPlans.purchase"), NONE);
        }
        return new Access(user.id(), user.name(),
                optionalUnits(actor, "stockPlans", "stockPlans.submit"),
                optionalUnits(actor, "stockPlans", "stockPlans.review"),
                optionalUnits(actor, "stockPlans", "stockPlans.purchase"),
                optionalUnits(actor, "stockPlans", "stockPlans.purchase", "stockPlans.export"),
                ship, NONE, receive,
                optionalUnits(actor, "stockPlans", "stockPlans.review", "stockPlans.reviewExport"),
                NONE, optionalUnits(actor, "arrivals"));
    }

    public PageResponse<StockPlans.PlanSummary> list(Actor actor, boolean arrivals, StockPlans.Query query,
                                                    int page, int size) {
        return plans.list(readScope(actor, arrivals), query, page, size);
    }

    public PageResponse<StockPlans.ArrivalBatch> batches(Actor actor, StockPlans.BatchQuery query,
                                                        int page, int size) {
        return plans.batches(readScope(actor, true), query, page, size);
    }

    public Detail detail(Actor actor, boolean arrivals, long id) {
        return plans.detail(readScope(actor, arrivals), id);
    }

    /** 订单详情沿用备货页的审批、采购范围。arrivalLink 单独记录获准查看到货的收货仓。 */
    public List<StockPlans.UrgentPlanLink> urgentPlanLinks(Actor actor, String orderNo) {
        var scope = readScope(actor, false);
        if (scope.review().isEmpty() && scope.purchase().isEmpty() && scope.arrivalLink().isEmpty()) {
            return List.of();
        }
        return plans.urgentPlanLinks(scope, orderNo);
    }

    public boolean hasImage(Actor actor, String key) {
        var permissions = actor.access().permissions();
        return (permissions.containsKey("stockPlans") && plans.hasImage(readScope(actor, false), key))
                || (permissions.containsKey("arrivals") && plans.hasImage(readScope(actor, true), key));
    }

    public StockPlans.Metrics metrics(Actor actor, boolean arrivals, StockPlans.Query query) {
        return plans.metrics(readScope(actor, arrivals), query);
    }

    public List<StockPlans.PlanSummary> exportBatch(Actor actor, boolean arrivals, StockPlans.Query query,
                                                    Long beforeId) {
        var exportUnits = arrivals ? units(actor, "arrivals", "arrivals.export")
                : units(actor, "stockPlans", "stockPlans.listExport");
        return plans.exportBatch(readScope(actor, arrivals), exportUnits, query, beforeId);
    }

    // 各写操作只带本操作权限。不能借助另一个角色较大的可见范围，向其未授权的仓发货或验收。
    private static Access applicationScope(Actor actor) {
        return new Access(actor.access().id(), actor.access().name(), units(actor, "stockPlans", "stockPlans.submit"),
                NONE, NONE, NONE, NONE, NONE, NONE);
    }

    public Detail export(Actor actor, long id) {
        var allowed = units(actor, "stockPlans", "stockPlans.purchase", "stockPlans.export");
        return plans.detail(new Access(actor.access().id(), actor.access().name(),
                NONE, NONE, allowed, allowed, NONE, NONE, NONE), id);
    }

    public Detail reviewExport(Actor actor, long id) {
        var detail = plans.detail(readScope(actor, false), id);
        if (!detail.plan().actions().contains("stockPlans.reviewExport")) {
            throw BizException.notFound("未找到可导出的待审批计划");
        }
        return detail;
    }

    @Transactional
    public long create(Actor actor, String requestKey, Form form) {
        Access scope = applicationScope(actor);
        long id = plans.create(scope, requestKey, resolve(scope, form));
        staff.record(actor, "备货计划", form.submit() ? "提交计划" : "新建草稿", "BH" + id, true);
        return id;
    }

    @Transactional
    public void edit(Actor actor, long id, long version, Form form) {
        Access scope = applicationScope(actor);
        plans.edit(scope, id, version, resolve(scope, form));
        staff.record(actor, "备货计划", form.submit() ? "提交计划" : "修改草稿", "BH" + id, true);
    }

    private Application resolve(Access access, Form form) {
        var options = warehouses.options(access.submit()).stream()
                .collect(Collectors.toMap(Option::id, Function.identity()));
        var skus = catalog.active(form.items().stream().map(Input::skuId).distinct().toList()).stream()
                .collect(Collectors.toMap(SkuDirectory.Sku::id, Function.identity()));
        Option header = requireWarehouse(options, form.warehouseId());
        String address = form.deliveryAddress() == null || form.deliveryAddress().isBlank()
                ? header.address() : form.deliveryAddress().strip();
        List<Demand> items = form.items().stream().map(input -> {
            var sku = skus.get(input.skuId());
            if (sku == null) {
                throw BizException.badRequest("销售规格不存在或已停用，请重新选择");
            }
            if (input.packQty() != null && input.packQty() != sku.packQty()) {
                throw BizException.versionConflict("商品箱规已变更，请核对数量并重新选择规格");
            }
            Option target = input.receivingWarehouseId() == null
                    ? header : requireWarehouse(options, input.receivingWarehouseId());
            // 同仓继承本单覆盖地址，分仓使用实际收货仓地址。提交后不再读取商品或仓库主档还原旧单。
            String targetAddress = target.id() == header.id() ? address : target.address();
            if (form.submit() && (address == null || address.isBlank()
                    || targetAddress == null || targetAddress.isBlank())) {
                throw BizException.badRequest("提交时请确认收货地址完整");
            }
            return new Demand(sku.id(), sku.skuCode(), sku.specSummary(), sku.productCode(), sku.productName(),
                    sku.categoryName(), input.unitMode(), input.inputQty(), sku.packQty(), input.expectedOn(),
                    target.id(), target.name(), targetAddress, sku.imageKey());
        }).toList();
        return new Application(form.submit(), form.planMonth(), header.id(), header.name(),
                address, form.remark(), items);
    }

    private static Option requireWarehouse(Map<Long, Option> options, long id) {
        Option warehouse = options.get(id);
        if (warehouse == null) {
            throw BizException.notFound("未找到可用收货仓");
        }
        return warehouse;
    }

    @Transactional
    public void deleteDraft(Actor actor, long id, long version) {
        plans.deleteDraft(applicationScope(actor), id, version);
        staff.record(actor, "备货计划", "删除草稿", "BH" + id, true);
    }

    @Transactional
    public long review(Actor actor, long id, long version, String requestKey, String decision, String comment) {
        var scope = new Access(actor.access().id(), actor.access().name(), NONE,
                units(actor, "stockPlans", "stockPlans.review"), NONE, NONE, NONE, NONE, NONE);
        long reviewId = plans.review(scope, id, version, requestKey, decision, comment);
        staff.record(actor, "备货计划", "APPROVED".equals(decision) ? "批准计划" : "驳回计划", "BH" + id, true);
        return reviewId;
    }

    @Transactional
    public long dispatch(Actor actor, long id, long version, StockPlans.Dispatch dispatch) {
        var allowed = units(actor, "stockPlans", "stockPlans.purchase", "arrivals", "arrivals.ship");
        var scope = new Access(actor.access().id(), actor.access().name(), NONE, NONE,
                allowed, NONE, allowed, NONE, NONE);
        var result = plans.dispatch(scope, id, version, dispatch);
        if (!dispatch.photoKeys().isEmpty()) {
            evidence.bind(scope.actorId(), dispatch.photoKeys(), "DELIVERY", result.id(), result.warehouseId());
        }
        staff.record(actor, "到货情况", "登记发货", "FH" + result.id(), true);
        return result.id();
    }

    @Transactional
    public long inspect(Actor actor, long id, long deliveryId, long version, StockPlans.Inspection inspection) {
        var allowed = units(actor, "arrivals", "arrivals.receive");
        var scope = new Access(actor.access().id(), actor.access().name(), NONE, NONE,
                NONE, NONE, NONE, allowed, allowed);
        long receiptId = plans.inspect(scope, id, deliveryId, version, inspection);
        staff.record(actor, "到货情况", "到货验收", "YS" + receiptId, true);
        return receiptId;
    }
}
