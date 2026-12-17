package com.rigour.mall.contract.internal;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.contract.api.ContractTemplate;
import com.rigour.mall.contract.api.OrderContractView;
import com.rigour.mall.contract.internal.model.PendingCheckoutAgreement;
import com.rigour.mall.foundation.IdGenerator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 下单触发的待签约合同及模板读取。 */
@Service
class DatabaseCheckoutContracts implements CheckoutContracts {
    private final CheckoutContractMapper mapper;
    private final IdGenerator ids;

    DatabaseCheckoutContracts(CheckoutContractMapper mapper, IdGenerator ids) {
        this.mapper = mapper;
        this.ids = ids;
    }

    @Override
    public List<ContractTemplate> activeTemplates(List<String> codes) {
        return codes.isEmpty() ? List.of() : mapper.activeTemplates(codes);
    }

    @Override
    public TemplateText preview(ContractTemplate template) {
        return mapper.preview(template);
    }

    @Override
    public OrderContractView forBuyer(String orderNo, String clubCode, String userNo) {
        return mapper.forBuyer(orderNo, clubCode, userNo, false);
    }

    @Override
    public ContractTemplate active(String templateCode, boolean lock) {
        if (templateCode == null || templateCode.isBlank()) {
            return null;
        }
        if (lock && !TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("锁定合同模板前需要下单事务");
        }
        return mapper.active(templateCode, lock);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void createPending(ContractTemplate template, String orderNo, String contractNo,
                              String clubCode, BigDecimal amount, int days, LocalDate dueDate) {
        var agreement = new PendingCheckoutAgreement(ids.nextId(), contractNo, orderNo, clubCode,
                template.templateCode(), template.versionNo(), amount, days, dueDate, "PENDING_SIGN");
        if (mapper.insert(agreement) != 1) {
            throw new IllegalStateException("待签约合同写入失败");
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public OrderContractView lockForRelease(String orderNo, String clubCode, String userNo) {
        return mapper.forBuyer(orderNo, clubCode, userNo, true);
    }

    @Override
    public List<SignedOrder> signedOrders(List<String> orderNos) {
        return orderNos.isEmpty() ? List.of() : mapper.signedOrders(orderNos);
    }
}
