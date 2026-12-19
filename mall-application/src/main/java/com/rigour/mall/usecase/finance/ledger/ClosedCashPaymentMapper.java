package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.finance.api.ledger.CashPaymentCandidate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 关单后到账的跨域只读候选，核对前仍需锁单并检查支付凭据。 */
@Mapper
interface ClosedCashPaymentMapper {
    List<CashPaymentCandidate> pending(@Param("since") LocalDateTime since,
                                       @Param("after") CashPaymentCandidate after,
                                       @Param("limit") int limit);
}
