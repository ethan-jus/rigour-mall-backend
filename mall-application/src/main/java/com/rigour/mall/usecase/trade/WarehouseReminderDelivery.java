package com.rigour.mall.usecase.trade;

import com.rigour.mall.supply.api.OrderSupplyReads;
import com.rigour.mall.supply.api.OrderWarehouseTask;
import com.rigour.mall.trade.api.MemberOrders;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 会员催发货登记后异步通知仓储。渠道不可用时保留原任务，不能凭登记时间推断送达。 */
@Component
public class WarehouseReminderDelivery {
    private static final Logger LOG = LoggerFactory.getLogger(WarehouseReminderDelivery.class);
    private static final int BATCH = 50;
    private final MemberOrders members;
    private final TradeOrderReads orders;
    private final OrderSupplyReads supply;
    private final ObjectProvider<Channel> channel;
    private long after;

    /** 仓储须按投递键去重并原子核实订单和任务，只通知仍有待发数量的仓。部分成功不得签发整批回执。 */
    @FunctionalInterface
    public interface Channel {
        Receipt remindPending(String deliveryKey, String orderNo, List<String> candidateTasks);
    }

    /** 受理回执只包含原投递键及可回查的非敏感凭据号，不代表人工已读。 */
    public record Receipt(String deliveryKey, String receiptNo) {}

    WarehouseReminderDelivery(MemberOrders members, TradeOrderReads orders, OrderSupplyReads supply,
                              ObjectProvider<Channel> channel) {
        this.members = members;
        this.orders = orders;
        this.supply = supply;
        this.channel = channel;
    }

    /** 重试前核对最新履约状态，仓库任务尚未创建时继续等待。外部调用不持有数据库行锁。 */
    @Scheduled(initialDelay = 60000, fixedDelay = 60000)
    public void deliver() {
        var gateway = channel.getIfAvailable();
        if (gateway == null) return;
        var batch = members.pendingReminders(after, BATCH);
        for (var item : batch) {
            try {
                var head = orders.find(item.orderNo());
                if (head == null || !MiniMemberOrders.canRemind(head)) {
                    members.finishReminder(item.id(), null);
                    continue;
                }
                var tasks = supply.tasks(Map.of(head.id(), head.orderNo())).stream()
                        .filter(t -> t.orderId() == head.id()).map(OrderWarehouseTask::taskNo)
                        .filter(no -> no != null && !no.isBlank()).distinct().toList();
                if (tasks.isEmpty()) continue;
                String key = Long.toString(item.id());
                var ack = gateway.remindPending(key, item.orderNo(), tasks);
                if (ack != null && key.equals(ack.deliveryKey()) && ack.receiptNo() != null
                        && ack.receiptNo().matches("[a-zA-Z0-9._:-]{1,128}")) {
                    members.finishReminder(item.id(), ack.receiptNo());
                } else {
                    LOG.warn("催发货未获得有效仓储回执，订单号={}", item.orderNo());
                }
            } catch (RuntimeException failure) {
                LOG.warn("催发货待重试，订单号={}，异常类型={}", item.orderNo(), failure.getClass().getSimpleName());
            }
        }
        after = batch.size() < BATCH ? 0 : batch.getLast().id();
    }
}
