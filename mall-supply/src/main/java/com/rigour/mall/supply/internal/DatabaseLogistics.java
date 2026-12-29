package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.supply.api.Logistics;
import com.rigour.mall.supply.internal.TrackingMapper.Bill;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
class DatabaseLogistics implements Logistics {
    private static final String PHONE_ERROR = "请核对寄件或收件电话尾号";
    private final AtomicBoolean running = new AtomicBoolean();
    private final TrackingMapper db;
    private final IdGenerator ids;
    private final ObjectMapper json;
    private final Kuaidi100 client;
    private final TransactionTemplate transaction;

    DatabaseLogistics(TrackingMapper db, IdGenerator ids, ObjectMapper json, Kuaidi100 client,
                      TransactionTemplate transaction) {
        this.db = db;
        this.ids = ids;
        this.json = json;
        this.client = client;
        this.transaction = transaction;
    }

    void warehouse(Kind kind, String no, long warehouse, String carrier, String number, String phoneTail) {
        if (client.enabled) {
            register(new Parcel(kind, no, 0), kind + ":" + no, carrier, number,
                    phoneTail == null ? db.phone(warehouse) : phoneTail);
        }
    }

    @Override
    public void register(Parcel parcel, String owner, String carrier, String number, String phone) {
        if (!client.enabled || number == null || number.isBlank()) {
            return;
        }
        String code = Kuaidi100.code(carrier);
        String tracking = number.strip();
        boolean required = "shunfeng".equals(code) || "zhongtong".equals(code);
        String tail = required && phone != null && phone.matches(".*[0-9]{4}")
                ? phone.substring(phone.length() - 4) : null;
        String error = null;
        if (code.isEmpty()) {
            error = "承运商暂不支持自动跟踪";
        } else if (!tracking.matches("[A-Za-z0-9_-]{6,40}")) {
            error = "该运单格式暂不支持自动跟踪";
        } else if (required && tail == null) {
            error = "缺少寄件或收件电话尾号";
        }
        db.insert(ids.nextId(), owner, code, tracking, tail, error);
        db.link(ids.nextId(), parcel, owner, code, tracking);
        if (parcel.kind() == Kind.CUSTOMER) {
            db.projectLinked(ids.nextId(), parcel.no());
        }
    }

    @Override
    public boolean visibleAtWarehouse(Parcel parcel, Set<Long> units) {
        return !units.isEmpty() && switch (parcel.kind()) {
            case CUSTOMER, TRANSFER, PURCHASE -> db.visible(parcel, units);
            default -> false;
        };
    }

    @Override
    public Trace trace(Parcel parcel) {
        var bill = db.find(parcel);
        if (bill == null) {
            return new Trace("UNAVAILABLE", null, null, null, List.of(), "暂无承运商轨迹");
        }
        var nodes = bill.nodesJson() == null ? List.<Node>of() : List.of(json.readValue(bill.nodesJson(), Node[].class));
        return new Trace(bill.subscription(), bill.latestState(), instant(bill.syncedAt()), instant(bill.signedAt()),
                nodes, bill.lastError(), canCorrectPhone(bill));
    }

    private static Instant instant(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }

    @Override
    public Shipment shipment(String no) {
        return db.shipment(no);
    }

    private boolean canCorrectPhone(Bill bill) {
        return client.enabled && bill != null && "UNAVAILABLE".equals(bill.subscription())
                && ("shunfeng".equals(bill.carrierCode()) || "zhongtong".equals(bill.carrierCode()))
                && bill.trackingNo().matches("[A-Za-z0-9_-]{6,40}");
    }

    @Override
    public Trace correctPhone(Parcel parcel, String phoneTail) {
        if (phoneTail == null || !phoneTail.matches("[0-9]{4}")) {
            throw BizException.badRequest("请输入四位电话尾号");
        }
        var bill = db.find(parcel);
        if (!canCorrectPhone(bill)) {
            throw BizException.stateConflict("此运单当前无法补录电话尾号");
        }
        if (db.claimCorrection(bill) == 0) {
            throw BizException.stateConflict("近期已查询，请十分钟后再试");
        }
        long version = bill.version() + 1;
        try {
            var reply = client.query(bill, phoneTail);
            Kuaidi100.checkPhone(bill, reply);
            var snapshot = Kuaidi100.parse(bill, reply);
            if (older(bill, snapshot) || !save(bill, version, snapshot, phoneTail)) {
                throw BizException.stateConflict("轨迹未更新，请重新打开查看");
            }
        } catch (Kuaidi100.PhoneMismatch ex) {
            db.requirePhone(bill.id(), version, PHONE_ERROR);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw BizException.stateConflict("物流同步中断，请稍后再试");
        } catch (IOException | JacksonException | IllegalArgumentException | java.time.DateTimeException ex) {
            throw BizException.stateConflict("未获取有效轨迹，尾号未保存，请十分钟后再试");
        }
        return trace(parcel);
    }

    @Override
    public Trace refresh(Parcel parcel) {
        var bill = db.find(parcel);
        if (client.enabled && bill != null && !"UNAVAILABLE".equals(bill.subscription())
                && !"CLOSED".equals(bill.subscription())) {
            if (!sync(bill, true)) {
                throw BizException.stateConflict("近期已同步，请十分钟后再刷新");
            }
        }
        return trace(parcel);
    }

    @Scheduled(initialDelay = 30000, fixedDelay = 30000)
    void synchronize() {
        if (!client.enabled || !running.compareAndSet(false, true)) {
            return;
        }
        // 外部网络请求不能占用商城共用的调度线程。
        Thread.startVirtualThread(() -> {
            try {
                for (var bill : db.due()) {
                    if (Thread.currentThread().isInterrupted()) {
                        break;
                    }
                    sync(bill, false);
                }
            } finally {
                running.set(false);
            }
        });
    }

    // 短租约跨实例抢占，网络请求不占用发货事务；迟到的查询响应不能覆盖期间收到的推送。
    private boolean sync(Bill bill, boolean manual) {
        if (db.claim(bill, manual) == 0) {
            return false;
        }
        long version = bill.version() + 1;
        try {
            if ("PENDING".equals(bill.subscription())) {
                if (client.subscribe(bill)) {
                    db.subscribed(bill.id(), version);
                } else {
                    db.retry(bill.id(), version, "订阅失败，请核对承运商与单号或重试");
                }
            } else {
                var reply = client.query(bill, bill.phoneTail());
                Kuaidi100.checkPhone(bill, reply);
                var snapshot = Kuaidi100.parse(bill, reply);
                if (older(bill, snapshot)) {
                    db.retry(bill.id(), version, "暂未获得更新的物流轨迹");
                } else {
                    save(bill, version, snapshot);
                }
            }
        } catch (Kuaidi100.PhoneMismatch ex) {
            db.requirePhone(bill.id(), version, PHONE_ERROR);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            db.retry(bill.id(), version, "物流同步中断");
        } catch (IOException | JacksonException | IllegalArgumentException | java.time.DateTimeException ex) {
            db.retry(bill.id(), version, "暂未获取有效物流信息，请稍后重试");
        }
        return true;
    }

    @Override
    public boolean callback(long id, String param, String sign) {
        if (!client.valid(id, param, sign)) {
            return false;
        }
        var bill = db.get(id);
        if (bill == null || "UNAVAILABLE".equals(bill.subscription())) {
            return false;
        }
        try {
            var body = json.readTree(param);
            String status = body.path("status").asString("");
            if ("abort".equals(status)) {
                var result = body.path("lastResult");
                if (!bill.trackingNo().equalsIgnoreCase(result.path("nu").asString(""))
                        || !bill.carrierCode().equals(result.path("com").asString(""))) {
                    return false;
                }
                // 监控中止只切换一次同步方式。回调重放不计入实际补查失败次数。
                if ("CLOSED".equals(bill.subscription()) || "POLL_ONLY".equals(bill.subscription())) {
                    return true;
                }
                if (bill.latestAt() != null && result.path("data").isArray()
                        && !result.path("data").isEmpty() && older(bill, Kuaidi100.parse(bill, result))) {
                    return true;
                }
                return db.abort(id, bill.version()) == 1;
            }
            if (!"polling".equals(status) && !"shutdown".equals(status)) {
                return false;
            }
            var snapshot = Kuaidi100.parse(bill, body.path("lastResult"));
            if (older(bill, snapshot) || (snapshot.latest().equals(bill.latestAt())
                    && snapshot.state().equals(bill.latestState())
                    && snapshot.nodes().equals(List.of(json.readValue(bill.nodesJson(), Node[].class))))) {
                return true;
            }
            return save(bill, bill.version(), snapshot);
        } catch (JacksonException | IllegalArgumentException | java.time.DateTimeException ex) {
            return false;
        }
    }

    boolean older(Bill bill, Kuaidi100.Snapshot snapshot) {
        if (bill.latestAt() == null || snapshot.latest().isAfter(bill.latestAt())) {
            return false;
        }
        if (snapshot.latest().isBefore(bill.latestAt()) || "CLOSED".equals(bill.subscription())) {
            return true;
        }
        // 同一秒可能有多个扫描节点，较短的旧快照不得抹去已经接收的历史。
        var previous = List.of(json.readValue(bill.nodesJson(), Node[].class));
        return !snapshot.nodes().containsAll(previous);
    }

    private boolean save(Bill bill, long version, Kuaidi100.Snapshot snapshot) {
        return save(bill, version, snapshot, null);
    }

    private boolean save(Bill bill, long version, Kuaidi100.Snapshot snapshot, String phoneTail) {
        var signed = "SIGNED".equals(snapshot.state()) ? snapshot.latest() : null;
        boolean terminal = signed != null || "RETURNED".equals(snapshot.state()) || "REJECTED".equals(snapshot.state());
        String ongoing = phoneTail != null || "POLL_ONLY".equals(bill.subscription()) ? "POLL_ONLY" : "ACTIVE";
        return Boolean.TRUE.equals(transaction.execute(status -> {
            if (db.update(bill.id(), version, snapshot.state(), snapshot.latest(), signed,
                    json.writeValueAsString(snapshot.nodes()), terminal ? "CLOSED" : ongoing, terminal, phoneTail) == 0) {
                return false;
            }
            // 只投影到仓库物流缓存。严禁创建交易验收回执或推进入库。
            for (long shipment : db.shipments(bill.id())) {
                db.project(ids.nextId(), shipment, bill.id());
            }
            return true;
        }));
    }
}
