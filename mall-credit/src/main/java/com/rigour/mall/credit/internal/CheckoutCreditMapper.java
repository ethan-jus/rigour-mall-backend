package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.CreditConditions;
import java.math.BigDecimal;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 可用档位及旧订单放行凭据。 */
@Mapper
interface CheckoutCreditMapper {
    List<CreditConditions> options(@Param("clubCode") String clubCode);

    CreditConditions conditions(@Param("clubCode") String clubCode,
                                @Param("termCode") String termCode, @Param("lock") boolean lock);

    Long lockReservation(@Param("orderNo") String orderNo, @Param("clubCode") String clubCode,
                         @Param("amount") BigDecimal amount);
}
