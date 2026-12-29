package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.contract.api.OrderContractView;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.trade.view.MiniContractPage;
import com.rigour.mall.usecase.trade.checkout.SignedContractArchive;
import com.rigour.mall.usecase.trade.view.MiniCreditNotice;
import com.rigour.mall.usecase.trade.view.MiniOrderContract;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 用原下单人的会员编号授权，不以当前俱乐部、门店角色或联系人电话替代。 */
@Service
public class MiniOrderContractQueries {
    private final CheckoutBuyerReads buyers;
    private final TradeOrderReads orders;
    private final CheckoutContracts contracts;
    private final OrderContractFiles files;
    private final MiniContractMapper mapper;
    private final SignedContractArchive archive;

    MiniOrderContractQueries(CheckoutBuyerReads buyers, TradeOrderReads orders, CheckoutContracts contracts,
                             OrderContractFiles files, MiniContractMapper mapper, SignedContractArchive archive) {
        this.archive = archive;
        this.mapper = mapper;
        this.buyers = buyers;
        this.orders = orders;
        this.contracts = contracts;
        this.files = files;
    }

    private String buyerNo(long userId) {
        var buyer = buyers.findActiveBuyer(userId);
        if (buyer == null || buyer.userNo() == null || buyer.userNo().isBlank()
                || buyer.verifiedPhone() == null || buyer.verifiedPhone().isBlank() || buyer.phoneVerifiedAt() == null) {
            throw TradeError.CONTRACT_PHONE_REQUIRED.exception();
        }
        return buyer.userNo();
    }

    /** 同一会员、同一北京时间日期及同一数据库快照下统计和分页，避免逐单读取正文或签发文件地址。 */
    @Transactional(readOnly = true)
    public MiniContractPage page(long userId, MiniContractPage.Filter filter, int page, int size) {
        PageResponse.validate(page, size);
        String userNo = buyerNo(userId);
        var today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        var counts = mapper.counts(userNo, today);
        long total = counts.totalFor(filter);
        long offset = (page - 1L) * size;
        List<MiniContractPage.Item> rows = offset >= total ? List.of()
                : mapper.page(userNo, today, filter.name(), offset, size);
        return new MiniContractPage(rows, total, page, size, counts);
    }

    @Transactional(readOnly = true)
    public PageResponse<MiniCreditNotice> notices(long userId, String orderNo, int page, int size) {
        PageResponse.validate(page, size);
        String userNo = buyerNo(userId);
        long total = mapper.noticeCount(userNo, orderNo);
        long offset = (page - 1L) * size;
        List<MiniCreditNotice> rows = offset >= total ? List.of() : mapper.notices(userNo, orderNo, offset, size);
        return PageResponse.of(rows, total, page, size);
    }

    @Transactional(readOnly = true)
    public MiniOrderContract contract(long userId, String orderNo, boolean includeSignature) {
        String userNo = buyerNo(userId);
        var order = orders.find(orderNo);
        if (order == null || !userNo.equals(order.userNo()) || order.clubCode() == null || order.clubCode().isBlank()
                || order.settlementMode() != OrderSettlementMode.CREDIT) {
            throw unavailable();
        }
        var agreement = contracts.forBuyer(order.orderNo(), order.clubCode(), userNo);
        if (agreement == null || ("PENDING_SIGN".equals(agreement.status())
                && order.workflowStatus() != OrderWorkflowStatus.PENDING_SIGN)) {
            throw unavailable();
        }
        if (order.creditDays() != null && order.creditDays() != agreement.creditDays()
                || agreement.amount().compareTo(order.payableAmount()) != 0) {
            throw TradeError.CONTRACT_TERMS_MISMATCH.exception();
        }
        return preview(order, agreement, userId, includeSignature);
    }

    private MiniOrderContract preview(OrderHead order, OrderContractView agreement, long userId, boolean includeSignature) {
        boolean signed = "SIGNED".equals(agreement.status()) && agreement.signedAt() != null;
        boolean hasSignature = signed && archive.hasSignature(order.id(), agreement.contractNo(),
                agreement.signatureFileKey(), agreement.signatureDigest(), userId);
        var content = AgreementContent.render(orders, order, agreement);
        String sealKey = agreement.sealFileKey();
        String sealUrl = files.sealUrl(sealKey);
        return new MiniOrderContract(order.orderNo(), agreement.contractNo(), order.clubCode(),
                agreement.templateCode(), agreement.versionNo(), agreement.title(), content.text(), content.missing(),
                agreement.status(), agreement.creditDays(), agreement.dueDate(), agreement.amount(),
                agreement.partyAName(), agreement.partyBName(), agreement.signerName(), agreement.creditLimit(),
                order.createdAt().toInstant(ZoneOffset.UTC), agreement.signedAt(),
                sealUrl, sealKey != null && !sealKey.isBlank() && sealUrl == null,
                files.signedContract(agreement.status(), agreement.signedPdfKey()),
                signed ? mapper.occupied(order.orderNo(), order.clubCode(), agreement.amount()) : null,
                hasSignature, includeSignature && hasSignature ? files.signedUrl(agreement.signatureFileKey()) : null);
    }

    private static BizException unavailable() {
        return TradeError.CONTRACT_INVISIBLE.exception();
    }
}
