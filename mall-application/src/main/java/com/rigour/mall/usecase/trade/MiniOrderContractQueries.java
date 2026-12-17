package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.contract.api.OrderContractView;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.trade.view.MiniOrderContract;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 用原下单人的会员编号授权，不以当前俱乐部、门店角色或联系人电话替代。 */
@Service
public class MiniOrderContractQueries {
    private final CheckoutBuyerReads buyers;
    private final TradeOrderReads orders;
    private final CheckoutContracts contracts;
    private final OrderContractFiles files;

    MiniOrderContractQueries(CheckoutBuyerReads buyers, TradeOrderReads orders, CheckoutContracts contracts,
                             OrderContractFiles files) {
        this.buyers = buyers;
        this.orders = orders;
        this.contracts = contracts;
        this.files = files;
    }

    @Transactional(readOnly = true)
    public MiniOrderContract contract(long userId, String orderNo) {
        var buyer = buyers.findActiveBuyer(userId);
        if (buyer == null || buyer.userNo() == null || buyer.userNo().isBlank()) {
            throw BizException.forbidden("会员信息不可用，请重新登录或联系客服");
        }
        var order = orders.find(orderNo);
        if (order == null || !buyer.userNo().equals(order.userNo()) || order.clubCode() == null
                || order.settlementMode() != OrderSettlementMode.CREDIT) {
            throw unavailable();
        }
        var agreement = contracts.forBuyer(order.orderNo(), order.clubCode(), buyer.userNo());
        if (agreement == null || ("PENDING_SIGN".equals(agreement.status())
                && order.workflowStatus() != OrderWorkflowStatus.PENDING_SIGN)) {
            throw unavailable();
        }
        if (order.creditDays() != null && order.creditDays() != agreement.creditDays()
                || agreement.amount().compareTo(order.payableAmount()) != 0) {
            throw BizException.stateConflict("订单与合同的成交金额或账期天数不一致，请联系运营核对");
        }
        return preview(order, agreement);
    }

    private MiniOrderContract preview(OrderHead order, OrderContractView agreement) {
        var content = AgreementContent.render(orders, order, agreement);
        return new MiniOrderContract(order.orderNo(), agreement.contractNo(), order.clubCode(),
                agreement.templateCode(), agreement.versionNo(), agreement.title(), content.text(), content.missing(),
                agreement.status(), agreement.creditDays(), agreement.dueDate(), agreement.amount(),
                order.createdAt().toInstant(ZoneOffset.UTC), agreement.signedAt(),
                files.signedContract(agreement.status(), agreement.signedPdfKey()));
    }

    private static BizException unavailable() {
        return BizException.notFound("订单合同不存在或无权查看");
    }
}
