package com.rigour.mall.contract.internal;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.contract.api.ContractNumber;
import com.rigour.mall.contract.api.ContractTemplate;
import com.rigour.mall.contract.api.OrderContractView;
import com.rigour.mall.contract.api.SignedCheckoutAgreement;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PrefixedId;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 签署授权、合同模板与订单签约依据的读取和冻结。 */
@Service
class DatabaseCheckoutContracts implements CheckoutContracts {
    private static final PrefixedId ORDER = new PrefixedId("DD");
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
    public SigningAuthority authority(String clubCode, String userNo, boolean lock) {
        if (blank(clubCode) || blank(userNo)) {
            return null;
        }
        if (lock && !TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("锁定签约授权前需要下单事务");
        }
        var authorization = mapper.authority(clubCode, userNo, lock);
        if (authorization == null || blank(authorization.buyerName()) || blank(authorization.buyerCode())
                || blank(authorization.sellerName()) || blank(authorization.sellerCode())
                || blank(authorization.signerName()) || blank(authorization.authorizationNo())) {
            return null;
        }
        return authorization;
    }

    /** 全角空格、不换行空格和零宽格式字符都不能代替签约资料。 */
    private static boolean blank(String value) {
        return value == null || value.codePoints().allMatch(c -> Character.isWhitespace(c)
                || Character.isSpaceChar(c) || Character.getType(c) == Character.FORMAT);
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
    public SignedCheckoutAgreement lockForCreation(NewOrder order) {
        validateReferences(order.template(), order.orderNo(), order.contractNo(), order.clubCode());
        return mapper.lockForCreation(order);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void createSigned(ContractTemplate template, String orderNo, String contractNo, String clubCode,
                             BigDecimal amount, int days, LocalDate dueDate, SignedCheckoutAgreement evidence) {
        validateReferences(template, orderNo, contractNo, clubCode);
        if (evidence == null || !evidence.receiptMessage().startsWith("mall-credit-v1\n" + contractNo + "\n")) {
            throw BizException.stateConflict("签署回执与本次合同不一致，请重新确认订单");
        }
        if (authority(clubCode, evidence.signerUserNo(), true) == null
                || mapper.insertSigned(ids.nextId(), template, orderNo, contractNo, clubCode, amount, days, dueDate,
                        evidence) != 1) {
            throw BizException.stateConflict("签约授权或合同版本已失效，请重新确认订单");
        }
    }

    private static void validateReferences(ContractTemplate template, String orderNo, String contractNo, String clubCode) {
        if (!ORDER.matches(orderNo, ContractNumber.orderId(contractNo))) {
            throw BizException.stateConflict("合同编号与销售订单不匹配，请重新确认订单");
        }
        if (blank(clubCode) || template == null || blank(template.templateCode())) {
            throw BizException.stateConflict("缺少签约俱乐部或合同模板编号，请重新确认订单");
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
