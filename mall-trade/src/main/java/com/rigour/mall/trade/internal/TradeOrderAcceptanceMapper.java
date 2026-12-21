package com.rigour.mall.trade.internal;

import com.rigour.mall.trade.api.TradeOrderAcceptances.Acceptance;
import com.rigour.mall.trade.api.TradeOrderAcceptances.AcceptedLine;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 由调用方先锁交易单和该批次出库记录，再核验、登记签收并更新订单。 */
@Mapper
interface TradeOrderAcceptanceMapper {
    Boolean existing(@Param("r") Acceptance receipt, @Param("utc") LocalDateTime utc);

    List<AcceptedLine> details(@Param("acceptanceNo") String acceptanceNo);

    int register(@Param("id") long id, @Param("r") Acceptance receipt, @Param("utc") LocalDateTime utc,
                 @Param("employeeId") Long employeeId);

    /**
     * @param id 签收明细主键
     * @param line 订单来源行及本批最终实签、拒收件数
     * @param shortQty 实发扣除实签与拒收后的短收件数
     */
    record ReceiptRow(long id, AcceptedLine line, int shortQty) {}

    int insertLines(@Param("id") long id, @Param("acceptanceNo") String acceptanceNo,
                    @Param("employeeId") Long employeeId, @Param("rows") List<ReceiptRow> rows);

    int increment(@Param("orderNo") String orderNo, @Param("actorId") Long actorId,
                  @Param("lines") List<AcceptedLine> lines);

    int advance(@Param("orderNo") String orderNo, @Param("actorId") Long actorId,
                @Param("before") String before, @Param("after") String after);

    int log(@Param("id") long id, @Param("r") Acceptance receipt, @Param("before") String before,
            @Param("after") String after, @Param("remark") String remark,
            @Param("utc") LocalDateTime utc, @Param("employeeId") Long employeeId);
}
