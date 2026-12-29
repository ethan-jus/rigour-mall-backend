package com.rigour.mall.usecase.aftersale;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.aftersale.api.AfterSaleCases.Event;
import com.rigour.mall.aftersale.api.AfterSaleCases.Head;
import com.rigour.mall.aftersale.api.AfterSaleCases.Item;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.supply.api.AfterSaleInventory;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Apply;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Check;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Closure;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Posting;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Quality;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Receipt;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Reserve;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Result;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Return;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Review;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Ship;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Stage;
import com.rigour.mall.usecase.aftersale.AfterSaleQueries.Context;
import com.rigour.mall.usecase.trade.AdminOrderIdempotency;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AfterSaleCommands {
    private final AfterSaleQueries queries;
    private final AfterSaleCases cases;
    private final TradeOrderAdministration orders;
    private final AdminOrderIdempotency retries;
    private final AfterSaleFiles files;
    private final IdGenerator ids;
    private final StaffPlatform staff;
    private final AfterSaleInventory inventory;
    private final AfterSaleFulfillment fulfillment;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate inspection;

    AfterSaleCommands(
            AfterSaleQueries queries,
            AfterSaleCases cases,
            TradeOrderAdministration orders,
            AdminOrderIdempotency retries,
            AfterSaleFiles files,
            IdGenerator ids,
            StaffPlatform staff,
            AfterSaleInventory inventory,
            AfterSaleFulfillment fulfillment,
            ApplicationEventPublisher events,
            PlatformTransactionManager transactions) {
        this.queries = queries;
        this.cases = cases;
        this.orders = orders;
        this.retries = retries;
        this.files = files;
        this.ids = ids;
        this.staff = staff;
        this.inventory = inventory;
        this.fulfillment = fulfillment;
        this.events = events;
        this.inspection = new TransactionTemplate(transactions);
        this.inspection.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public long upload(AfterSaleAccess access, String orderNo, String no, Stage stage, Long itemId, MultipartFile file) {
        long target;
        if (stage == Stage.APPLY) {
            var options = queries.options(access, orderNo);
            if (options.items().stream().noneMatch(i -> i.available() > 0)) {
                throw BizException.stateConflict("没有可申请的商品");
            }
            target = queries.order(access, orderNo).id();
        } else {
            if (no == null) {
                throw BizException.badRequest("缺少售后单号");
            }
            var context = queries.context(access, orderNo, no);
            if (stage == Stage.RETURN_SHIP) {
                enabled(context.actions(), stage.name());
                target = context.head().id();
            } else {
                if (itemId == null) {
                    throw BizException.badRequest("缺少售后明细");
                }
                enabled(context.actions(context.item(itemId)), stage.name());
                target = itemId;
            }
        }
        return files.upload(access, stage, target, file);
    }

    /** 与签收、发票共用交易行锁，等待锁后重新读取占量。只缓存售后编号，不缓存授权数据。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result apply(AfterSaleAccess access, String orderNo, String key, Apply form) {
        // 缺少代申请权限时，不查订单是否存在，也不持有其交易锁。
        AfterSaleAccess.require(access.mini() || access.sales("Apply"));
        lock(access, orderNo, "");
        var order = queries.order(access, orderNo);
        var options = queries.options(access, orderNo);
        var candidates = options.items().stream().collect(Collectors.toMap(AfterSaleView.Goods::receiptId, g -> g));
        for (var line : form.items()) {
            if (!candidates.containsKey(line.receiptId())) {
                throw AfterSaleAccess.missing();
            }
        }
        return retries.run(access.id(), "AF_APPLY_" + access.uploader(), key, List.of(orderNo, form),
                Result.class, () -> {
                    long id = ids.nextId();
                    String no = "SH" + id;
                    var head = new Head(id, no, orderNo, order.userNo(), form.type().name(),
                            access.mini() ? "MINI" : "ADMIN", "PENDING_REVIEW", form.reason().strip(),
                            form.description(), 1, null, access.employee(), order.clubCode());
                    changed(cases.create(head));
                    var selected = new HashSet<Long>();
                    for (var line : form.items()) {
                        var goods = candidates.get(line.receiptId());
                        if (!selected.add(line.receiptId()) || line.quantity() > goods.available()) {
                            throw BizException.stateConflict("请勿重复选取或超过实签可申请量，请刷新");
                        }
                        var item = new Item(ids.nextId(), no, orderNo, goods.shipmentNo(), goods.itemKind(),
                                goods.sourceId(), goods.skuCode(), goods.receiptId(), line.quantity(), 0, 0,
                                "WAITING", head.status(), head.type(), head.source(), head.reason(), null, null);
                        changed(cases.addItem(item, access.employee()));
                    }
                    files.bind(access, no, Stage.APPLY, null, order.id(), form.fileIds());
                    return audit(access, no, "申请售后");
                });
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result review(AfterSaleAccess access, String orderNo, String no, String key, Review form) {
        AfterSaleAccess.require(access.sales("Review"));
        if (!form.approve() && blank(form.remark())) {
            throw BizException.badRequest("remark", "驳回必须填写原因");
        }
        return process(access, orderNo, no, key, "REVIEW", form.version(), form, null, context -> {
            for (var item : context.items()) {
                changed(cases.progress(item, form.approve() ? item.applied() : 0, 0,
                        form.approve() ? "WAITING" : "REJECTED", access.id()));
            }
            var event = new Event(ids.nextId(), no, "REVIEW", access.id(), form.remark(), null, null,
                    null, null, null, null, null);
            return record(context, event, form.approve() ? "APPROVED" : "REJECTED", List.of());
        });
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result register(AfterSaleAccess access, String orderNo, String no, String key, Return form) {
        AfterSaleAccess.require(access.mini() || access.sales("Return"));
        boolean express = form.mode() == AfterSaleForms.ReturnMode.EXPRESS;
        if (express && (blank(form.carrier()) || blank(form.trackingNo()) || form.fileIds().isEmpty())) {
            throw BizException.badRequest("邮寄请填写承运方、运单号并上传凭证");
        }
        if (!express && blank(form.remark())) {
            throw BizException.badRequest("remark", "取货请填写实际交接情况");
        }
        return process(access, orderNo, no, key, "RETURN_SHIP", form.version(), form, null, context -> {
            var event = new Event(ids.nextId(), no, "RETURN_SHIP", access.employee(), form.remark(),
                    form.mode().name(), express ? form.carrier() : null, express ? form.trackingNo() : null,
                    null, null, null, null);
            if (express) {
                events.publishEvent(new AfterSaleTracking.Dispatch(event, context.order().id(), form.phoneTail()));
            }
            return record(context, event, "RETURNING", form.fileIds());
        });
    }

    /** 先完成核收并归还数据库连接，再触发清算。回放旧请求不会再次产生通知。 */
    public Result check(AfterSaleAccess access, String orderNo, String no, String key, Check form) {
        var received = new ArrayList<AfterSaleFulfillment.Received>(1);
        var result = inspection.execute(tx -> inspect(access, orderNo, no, key, form, received::add));
        received.forEach(events::publishEvent);
        return result;
    }

    private Result inspect(AfterSaleAccess access, String orderNo, String no, String key, Check form,
                           Consumer<AfterSaleFulfillment.Received> received) {
        return process(access, orderNo, no, key, "WAREHOUSE_CHECK", form.version(), form, form.itemId(), context -> {
            var item = context.item(form.itemId());
            int remaining = item.approved() - item.received();
            boolean exchange = "EXCHANGE".equals(item.type());
            String progress = checkProgress(form, remaining, exchange);
            if (!"DIFFERENCE".equals(progress)) {
                var line = AfterSaleFulfillment.line(item, context.batch());
                if (!inventory.receive(line, exchange, access.id())) {
                    progress = "WAIT_STOCK";
                }
            }
            changed(cases.progress(item, item.approved(), item.received() + form.quantity(), progress, access.id()));
            var event = new Event(ids.nextId(), no, "WAREHOUSE_CHECK", access.id(), form.remark(),
                    null, null, null, item.id(), form.quantity(), form.quality().name(), null);
            var result = record(context, event, "INSPECTING", form.fileIds());
            if ("DONE".equals(progress)) {
                received.accept(new AfterSaleFulfillment.Received(orderNo, no));
            }
            return result;
        });
    }

    static String checkProgress(Check form, int remaining, boolean exchange) {
        if (form.quantity() > remaining || (form.quality() == Quality.REJECTED) != (form.quantity() == 0)) {
            throw BizException.badRequest("quantity", "拒收填零，其他实收件数须为正且不超过剩余核准件数");
        }
        if (form.quantity() < remaining || form.quality() != Quality.QUALIFIED) {
            if (blank(form.remark())) {
                throw BizException.badRequest("remark", "请记录差异及处理情况");
            }
            return "DIFFERENCE";
        }
        return exchange ? "RESEND" : "DONE";
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result ship(AfterSaleAccess access, String orderNo, String no, String key, Ship form) {
        if (form.fileIds() == null || form.fileIds().isEmpty() || form.fileIds().size() > 10) {
            throw BizException.badRequest("fileIds", "请上传 1 至 10 张补发商品照片");
        }
        boolean express = form.mode() == AfterSaleForms.DeliveryMode.EXPRESS;
        if (express && blank(form.trackingNo())) {
            throw BizException.badRequest("trackingNo", "快递补发请填写运单号");
        }
        return process(access, orderNo, no, key, "EXCHANGE_SHIP", form.version(), form, form.itemId(), context -> {
            var item = context.item(form.itemId());
            inventory.ship(AfterSaleFulfillment.line(item, context.batch()), access.id());
            changed(cases.progress(item, item.approved(), item.received(), "SENT", access.id()));
            var event = new Event(ids.nextId(), no, "EXCHANGE_SHIP", access.id(), form.remark(), form.mode().name(),
                    express ? form.carrier() : null, express ? form.trackingNo() : null,
                    item.id(), item.received(), null, null);
            if (express) {
                events.publishEvent(new AfterSaleTracking.Dispatch(event, context.order().id(), form.phoneTail()));
            }
            return record(context, event, "INSPECTING", form.fileIds());
        });
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result reserve(AfterSaleAccess access, String orderNo, String no, String key, Reserve form) {
        return process(access, orderNo, no, key, "RESERVE", form.version(), form, form.itemId(), context -> {
            var item = context.item(form.itemId());
            if (!inventory.reserve(AfterSaleFulfillment.line(item, context.batch()), access.id())) {
                throw BizException.stateConflict("本仓可用库存仍不足，请完成备货或调拨后重试");
            }
            changed(cases.progress(item, item.approved(), item.received(), "RESEND", access.id()));
            var event = new Event(ids.nextId(), no, "RESERVE", access.id(), null, null, null, null,
                    item.id(), item.received(), null, null);
            return record(context, event, "INSPECTING", List.of());
        });
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result receipt(AfterSaleAccess access, String orderNo, String no, String key, Receipt form) {
        AfterSaleAccess.require(access.sales("Close"));
        if (blank(form.remark())) {
            throw BizException.badRequest("remark", "请填写客户实际签收依据");
        }
        return process(access, orderNo, no, key, "EXCHANGE_RECEIPT", form.version(), form, form.itemId(), context -> {
            var item = context.item(form.itemId());
            changed(cases.progress(item, item.approved(), item.received(), "DONE", access.id()));
            var event = new Event(ids.nextId(), no, "EXCHANGE_RECEIPT", access.id(), form.remark(),
                    null, null, null, item.id(), item.received(), null, null);
            return record(context, event, "INSPECTING", List.of());
        });
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result settle(AfterSaleAccess access, String orderNo, String no, String key, Posting form) {
        AfterSaleAccess.require(access.sales("Close"));
        return process(access, orderNo, no, key, "SETTLE", form.version(), form, null, context -> {
            fulfillment.settle(orderNo, no);
            var event = new Event(ids.nextId(), no, "SETTLE", access.id(), null, null, null, null,
                    null, null, null, null);
            return record(context, event, "INSPECTING", List.of());
        });
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result close(AfterSaleAccess access, String orderNo, String no, String key, Closure form) {
        AfterSaleAccess.require(access.sales("Close"));
        return process(access, orderNo, no, key, "CLOSE", form.version(), form, null, context -> {
            if ("RETURN_REFUND".equals(context.head().type())) {
                fulfillment.verifyClose(orderNo, no);
            }
            var event = new Event(ids.nextId(), no, "CLOSE", access.id(), form.remark(), null, null, null,
                    null, null, null, null);
            return record(context, event, "COMPLETED", List.of());
        });
    }

    private Result process(AfterSaleAccess access, String orderNo, String no, String key, String action,
                           long version, Object request, Long itemId, Function<Context, Result> write) {
        String permission = switch (action) {
            case "WAREHOUSE_CHECK" -> "Check";
            case "EXCHANGE_SHIP", "RESERVE" -> "Ship";
            default -> "";
        };
        lock(access, orderNo, permission);
        var context = queries.context(access, orderNo, no);
        if (!permission.isEmpty()) {
            var origin = context.batch().origin(context.item(itemId));
            AfterSaleAccess.require(origin != null && access.warehouse(permission, origin.delivery()));
        } else if (!context.whole()) {
            throw AfterSaleAccess.missing();
        }
        return retries.run(access.id(), "AF_" + action + "_" + access.uploader(), key, List.of(orderNo, no, request),
                Result.class, () -> {
                    if (version != context.head().version()) {
                        throw BizException.versionConflict("售后单已更新，请刷新后核对");
                    }
                    enabled(itemId == null ? context.actions() : context.actions(context.item(itemId)), action);
                    return write.apply(context);
                });
    }

    private Result record(Context context, Event event, String status, List<Long> fileIds) {
        var access = context.access();
        var head = context.head();
        String tracking = "RETURN_SHIP".equals(event.stage()) ? event.trackingNo() : null;
        changed(cases.advance(head, status, tracking, access.employee()));
        changed(cases.append(event));
        if (event.itemId() != null) {
            changed(cases.addResult(ids.nextId(), event));
        }
        if (!fileIds.isEmpty()) {
            files.bind(access, head.no(), Stage.valueOf(event.stage()), event.id(),
                    event.itemId() == null ? head.id() : event.itemId(), fileIds);
        }
        return audit(access, head.no(), event.stage());
    }

    private Result audit(AfterSaleAccess access, String no, String action) {
        if (!access.mini()) {
            staff.record(access.actor(), "订单售后", action, no, true);
        }
        return new Result(no);
    }

    private void lock(AfterSaleAccess access, String orderNo, String warehouseAction) {
        // 先校验入口范围，避免通过交易锁区分订单是否存在。加锁后再核对单据归属和行权限。
        queries.requireScope(access, warehouseAction);
        if (orders.lockOrder(orderNo) == null) {
            throw AfterSaleAccess.missing();
        }
    }

    private static void enabled(List<String> actions, String action) {
        if (!actions.contains(action)) {
            throw BizException.stateConflict("当前阶段不可办理，请刷新后核对");
        }
    }

    private static void changed(int count) {
        if (count != 1) {
            throw BizException.stateConflict("售后记录已变更，请刷新");
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
