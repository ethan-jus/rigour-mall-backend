package com.rigour.mall.aftersale.api;

import java.time.LocalDateTime;

/**
 * 同一订单关联的售后主单及按商品行拆分的申请。
 *
 * @param id 售后申请内部 ID。
 * @param afterSaleNo 售后单业务编号。
 * @param requestedType 退货退款或换货原始类型。
 * @param status 售后当前原始状态。
 * @param itemKind SALE 实购或 GIFT 赠品，历史申请沿用实购语义。
 * @param orderItemId 关联订单商品行 ID。
 * @param quantity 对应订单商品实际申请件数。
 * @param trackingNo 已记录的退回运单号。
 * @param createdAt 申请时间，UTC。
 * @param updatedAt 最近处理时间，UTC。
 * @param returnedQty 退货实物核收完成的基础件数，无可核实记录时为空。
 * @param differenceReceivedQty 仓库核收差异尚未解决时的实收数量，不参与退换汇总。
 * @param exchangedQty 同一售后行已核收且补发签收的基础件数，缺依据时为空。
 */
public record OrderAfterSaleRead(
        long id,
        String afterSaleNo,
        String requestedType,
        String status,
        String itemKind,
        Long orderItemId,
        Integer quantity,
        String trackingNo,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        Integer returnedQty,
        Integer differenceReceivedQty,
        Integer exchangedQty) {}
