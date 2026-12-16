package com.rigour.mall.usecase.trade;

import com.rigour.mall.usecase.trade.view.OrderListRow;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单导出的单批授权结果及原始候选游标。
 *
 * @param rows 实际满足财务筛选条件的订单。
 * @param before 该批最后一个候选订单的创建时间。
 * @param beforeId 该批最后一个候选订单的主键。
 * @param hasMore 其后可能仍有候选订单。
 */
record OrderExportBatch(List<OrderListRow> rows, LocalDateTime before, long beforeId, boolean hasMore) {}
