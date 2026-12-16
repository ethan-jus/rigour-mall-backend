package com.rigour.mall.finance.internal.ledger;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 订单应收写入。按唯一订单号串联，不使用交易域主键。 */
@Mapper
interface OrderReceivableMapper {
    int open(@Param("id") long id, @Param("number") String number, @Param("orderNo") String orderNo,
             @Param("clubCode") String clubCode, @Param("amount") BigDecimal amount,
             @Param("dueDate") LocalDate dueDate);

    Long lockVersion(@Param("orderNo") String orderNo);

    int change(@Param("orderNo") String orderNo, @Param("clubCode") String clubCode,
               @Param("previous") BigDecimal previous, @Param("amount") BigDecimal amount,
               @Param("version") long version, @Param("actor") Long actor);
}
