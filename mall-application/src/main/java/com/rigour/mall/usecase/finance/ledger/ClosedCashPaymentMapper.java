package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.finance.api.ledger.CashPaymentCandidate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 关单后到账的跨域只读候选，核对前仍需锁单并检查支付凭据。 */
@Mapper
public interface ClosedCashPaymentMapper {
    /** 仅供异常扣款核对。后台删除的未成交订单仍须锁住原单，不能恢复业务可见性。 */
    String lockClosed(@Param("orderNo") String orderNo);

    List<CashPaymentCandidate> pending(@Param("since") LocalDateTime since,
                                       @Param("after") CashPaymentCandidate after,
                                       @Param("limit") int limit);
}
