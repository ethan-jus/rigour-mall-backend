package com.rigour.mall.credit.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rigour.mall.credit.api.CreditConditions;
import com.rigour.mall.credit.internal.model.CheckoutCreditReservation;
import java.math.BigDecimal;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 账期结算档位和额度相关的同库持久化。 */
@Mapper
interface CheckoutCreditMapper extends BaseMapper<CheckoutCreditReservation> {
    List<CreditConditions> options(@Param("clubCode") String clubCode);

    CreditConditions conditions(@Param("clubCode") String clubCode,
                                @Param("termCode") String termCode, @Param("lock") boolean lock);

    List<CreditConditions> firstTerms(@Param("clubCode") String clubCode,
                                      @Param("termCode") String termCode, @Param("lock") boolean lock);

    int openOnFirstOrder(@Param("id") long id, @Param("clubCode") String clubCode, @Param("limit") BigDecimal limit);

    int reserve(@Param("clubCode") String clubCode, @Param("accountId") long accountId, @Param("amount") BigDecimal amount);

    int insertMovement(@Param("id") long id, @Param("accountId") long accountId,
                       @Param("clubCode") String clubCode, @Param("orderNo") String orderNo, @Param("amount") BigDecimal amount);

    Long lockReservation(@Param("orderNo") String orderNo, @Param("clubCode") String clubCode,
                         @Param("amount") BigDecimal amount);
}
