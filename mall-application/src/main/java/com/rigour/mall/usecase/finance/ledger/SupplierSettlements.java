package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.PurchaseSettlement;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.LedgerPurchase;
import com.rigour.mall.supply.api.LedgerSupplyReads;
import com.rigour.mall.supply.api.SupplierDirectory;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 仅供已核验结算原单的内部调用方使用。仓库收货、备货报价、上传进项票均不能触发建账。 */
@Service
public class SupplierSettlements {
    private final LedgerSupplyReads supply;
    private final SupplierDirectory suppliers;
    private final FinanceLedgers ledgers;
    private final StaffPlatform staff;

    public SupplierSettlements(LedgerSupplyReads supply, SupplierDirectory suppliers,
                               FinanceLedgers ledgers, StaffPlatform staff) {
        this.supply = supply;
        this.suppliers = suppliers;
        this.ledgers = ledgers;
        this.staff = staff;
    }

    /** 一张确认单对应一张完整验收单。即使历史发货未填供应商，也必须由结算凭据明确指定合作方。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PurchaseSettlement.Result confirm(Actor actor, PurchaseSettlement input) {
        LedgerPolicy.require(actor, "payables", "confirm");
        if (input == null || input.receiptNo() == null || input.receiptNo().isBlank()
                || input.supplierCode() == null || input.supplierCode().isBlank()) {
            throw FinanceError.PAYABLE_EVIDENCE_INVALID.exception();
        }
        var lines = supply.purchases(List.of(input.receiptNo()));
        if (lines.isEmpty() || lines.stream().anyMatch(line -> !input.receiptNo().equals(line.receiptNo())
                || line.quantity() <= 0 || line.supplierCode() != null && !input.supplierCode().equals(line.supplierCode()))
                || lines.stream().mapToLong(LedgerPurchase::quantity).sum() != input.qualifiedQty()
                || suppliers.activeOptions().stream().noneMatch(s -> input.supplierCode().equals(s.supplierCode()))) {
            throw FinanceError.PAYABLE_ACCEPTANCE_MISMATCH.exception();
        }
        var result = ledgers.recognize(input, actor.access().id());
        if (result.created()) {
            staff.record(actor, "供应商账款", "确认采购结算", result.payableNo(), true);
        }
        return result;
    }
}
