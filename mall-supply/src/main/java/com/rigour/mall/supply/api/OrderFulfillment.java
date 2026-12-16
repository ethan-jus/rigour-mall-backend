package com.rigour.mall.supply.api;

import java.util.List;

/**
 * 仓储侧的销售订单履约接口。应用层负责订单授权、放行校验和跨模块事务。
 * 数量均为基础件，业务失败使用项目的 BizException。调用方不得传入客户端自行拼装的订单行。
 */
public interface OrderFulfillment {
    /**
     * 放行提交后，应用层在独立推送事务中锁单、复核待出库状态并调用本接口。
     * 仓储先按请求键识别重放，首次接单按整单实购行和赠品行创建各仓任务，先占现货，仅对缺口生成加急备货。
     * 接单失败仅回滚本次推送及仓储写入，保留已提交的订单放行和现金核销结果。
     * 缺货接单也算成功。同键同参重试必须返回首次接单快照，不再创建任务或预占。最新进度由查询接口读取。
     * 同键异参报 IDEMPOTENCY_KEY_REUSED，订单已用其他键建单或无有效发货仓报 STATE_CONFLICT。
     * 非法数量、重复行或行类型无效报 INVALID_PARAMETER。任一行失败，整单不落部分任务。
     */
    Progress createFulfillment(Create command);

    /**
     * 查询已获授权的有效订单，返回最新进度。未接单返回 NOT_STARTED 和空行集合。
     * 调用方先核验订单存在及可见性。订单号格式错误报 INVALID_PARAMETER。
     */
    Progress getFulfillmentProgress(String orderNo);

    /**
     * 预留，待双方确认放行后撤销规则再启用。调用方先锁单并确认交易允许整单撤销。
     * 拟仅撤销已接单且尚未出库的订单，释放预占。禁止用取消操作冲销已发货物。
     * 同键同参成功重试无副作用，同键异参报 IDEMPOTENCY_KEY_REUSED。
     * 未启用、未接单或已发生出库报 STATE_CONFLICT，不得静默成功。
     */
    void cancelFulfillment(Cancel command);

    /** orderNo 是正式订单号。requestKey 为 1 至 128 个可见 ASCII 字符，订单侧固定用 release- 加订单号。lines 为全部成交行。 */
    record Create(String orderNo, String requestKey, List<Line> lines) {}

    /**
     * itemKind 仅 SALE 或 GIFT。lineId 是对应实购或赠品快照的主键。
     * 每单按 itemKind 与 lineId 联合区分，不按 SKU 合并。quantity 为正数。
     */
    record Line(String itemKind, long lineId, String skuCode, String defaultWarehouseCode, int quantity) {}

    /** 整单撤销原因必填。该类型仅预留给未来获准的放行后撤销流程。 */
    record Cancel(String orderNo, String requestKey, String reason) {}

    /** 仓储进度独立于订单主状态。无任务和整单已撤销时 lines 为空集合。 */
    record Progress(String orderNo, Stage stage, List<LineProgress> lines) {}

    /**
     * 同一仓的多行可共享 taskNo。有效行满足 quantity = reservedQty + shortageQty + shippedQty。
     * reservedQty 是当前仍占用的件数，shortageQty 是尚未补占的件数，shippedQty 是累计实发件数。
     * urgentPlanNo 是关联的订单加急备货编号，无关联时为 null，补齐后保留原关联。
     */
    record LineProgress(
            String itemKind,
            long lineId,
            String taskNo,
            String warehouseCode,
            int quantity,
            int reservedQty,
            int shortageQty,
            int shippedQty,
            String urgentPlanNo) {}

    /** 已发部分时优先显示 PARTIAL_SHIPPED，各行缺口仍以 shortageQty 为准。 */
    enum Stage {
        NOT_STARTED,
        WAITING_STOCK,
        READY_TO_SHIP,
        PARTIAL_SHIPPED,
        SHIPPED,
        CANCELLED
    }
}
