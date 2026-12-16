package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.finance.api.ledger.LedgerStatus;
import java.math.BigDecimal;

/** 只共享金额和结算状态。账款业务编号由具体业务单据提供。 */
interface LedgerRow {
    BigDecimal amount();
    BigDecimal paidAmount();
    BigDecimal unpaidAmount();
    LedgerStatus status();
}
