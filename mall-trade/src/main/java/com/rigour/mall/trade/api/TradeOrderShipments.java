package com.rigour.mall.trade.api;

import java.time.Instant;
import java.util.List;

/** 交易侧接收客户配送实发结果。由出库用例在同一数据库事务内调用。 */
public interface TradeOrderShipments {
    /**
     * 记录一个实际出库的客户配送批次，按行累计实购已发量和赠品已发量，推进订单状态并记日志。
     * 应用层先完成仓库权限校验并锁定所属订单。已授权重试先判重，再校验新批次能否出库。
     * 先在同一事务写入客户配送单及全部配送明细，再调用本方法。每批对应同一订单、同一实际仓的同一任务。
     * 尚有待推的仓储接单请求时不得新增批次。出库时间与配送单精确到微秒，按实购或赠品类型、来源行及本批件数逐行核对。
     * 全部实购与赠品发齐才待签收。成功无返回值。
     * 相同 shipmentNo 与相同内容重放不重复累计，批次号复用且内容不同报 IDEMPOTENCY_KEY_REUSED。
     * 非正数量、重复行或行类型无效报 INVALID_PARAMETER。串单、超发或状态冲突报 STATE_CONFLICT。
     * 失败抛出 BizException，由应用层回滚同批出库及交易更新。
     */
    void recordShipment(Shipment shipment);

    /** 由应用层调用仓储公开查询，交易域不直接查仓储表。 */
    interface OriginLookup {
        /** 同事务锁读配送凭据。首次实发核对时间及明细，原批重放只核对任务与仓库归属。 */
        Origin lock(Shipment shipment, boolean replay);
    }

    /**
     * @param taskNo 本次实发的履约任务编号
     * @param warehouseCode 本次实发仓库编号
     */
    record Origin(String taskNo, String warehouseCode) {}

    /**
     * shipmentNo 是仓储生成的全局唯一客户配送批次号。shippedAt 使用 UTC 实际出库时刻，精度到微秒。
     * 仓库同一出库请求重试，沿用原批次号、出库时刻、操作人和明细。
     * actorId 是经过授权的出库操作人员工 ID，lines 仅含本批实发的来源行。
     */
    record Shipment(
            String orderNo,
            String shipmentNo,
            Instant shippedAt,
            long actorId,
            List<ShippedLine> lines) {}

    /** itemKind 为 SALE 或 GIFT。lineId 对应各自成交行，shippedQty 为本批实发增量，按基础件计。 */
    record ShippedLine(String itemKind, long lineId, int shippedQty) {}
}
