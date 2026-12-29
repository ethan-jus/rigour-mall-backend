package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.catalog.api.dto.Image;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.usecase.dictionary.ProductUnitLabels;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.contract.api.ContractNumber;
import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.contract.api.ContractTemplate;
import com.rigour.mall.contract.api.SignedCheckoutAgreement;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.trade.api.OrderFulfillmentStatus;
import com.rigour.mall.trade.api.TradeOrderApprovals;
import com.rigour.mall.usecase.trade.OrderContractFiles;
import com.rigour.mall.usecase.trade.OrderFulfillmentRelease;
import java.time.Instant;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.rigour.mall.credit.api.CheckoutCredit;
import com.rigour.mall.credit.api.CreditConditions;
import com.rigour.mall.customer.api.CheckoutClub;
import com.rigour.mall.customer.api.CheckoutCustomerReads;
import com.rigour.mall.finance.api.ledger.OrderReceivables;
import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.trade.api.OrderDefaultWarehouse;
import com.rigour.mall.trade.api.OrderPaymentStatus;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderSubmissionAddress;
import com.rigour.mall.trade.api.OrderSubmissionDraft;
import com.rigour.mall.trade.api.OrderSubmissionReceipt;
import com.rigour.mall.trade.api.SalesOrderNumber;
import com.rigour.mall.trade.api.TradeCheckoutOrders;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 小程序确认页询价、成交复核与同库订单事务。 */
@Service
public class MiniCheckout {
    private static final Logger LOG = LoggerFactory.getLogger(MiniCheckout.class);
    private final SystemDictionaries dictionaries;
    private final CheckoutBuyerReads buyers;
    private final CheckoutCustomerReads customers;
    private final TradeCheckoutOrders orders;
    private final TradeOrderReads orderReads;
    private final CheckoutCredit credit;
    private final CheckoutContracts contracts;
    private final OrderReceivables receivables;
    private final CheckoutCalculator calculator;
    private final QuoteTickets tickets;
    private final CosObjectStorage images;
    private final MiniCheckoutSubjects subjects;
    private final IdGenerator ids;
    private final TradeOrderApprovals approvals;
    private final SignedContractArchive archive;
    private final OrderContractFiles contractFiles;
    private final OrderFulfillmentRelease release;
    private final TransactionTemplate transaction;
    private final ContractReceipts receipts;
    private final ApprovalChannel channel;
    private final ApplicationEventPublisher events;

    MiniCheckout(CheckoutBuyerReads buyers, CheckoutCustomerReads customers, TradeCheckoutOrders orders,
            CheckoutCredit credit, CheckoutContracts contracts, CheckoutCalculator calculator, QuoteTickets tickets,
            CosObjectStorage images, MiniCheckoutSubjects subjects, TradeOrderReads orderReads,
            SystemDictionaries dictionaries, OrderReceivables receivables, IdGenerator ids,
            TradeOrderApprovals approvals, SignedContractArchive archive, OrderFulfillmentRelease release,
            PlatformTransactionManager manager, ContractReceipts receipts, ApprovalChannel channel,
            ApplicationEventPublisher events, OrderContractFiles contractFiles) {
        this.contractFiles = contractFiles;
        this.events = events;
        this.channel = channel;
        this.receipts = receipts;
        this.ids = ids;
        this.approvals = approvals;
        this.archive = archive;
        this.release = release;
        this.transaction = new TransactionTemplate(manager);
        transaction.setIsolationLevel(Isolation.READ_COMMITTED.value());
        this.receivables = receivables;
        this.dictionaries = dictionaries;
        this.orderReads = orderReads;
        this.buyers = buyers;
        this.customers = customers;
        this.orders = orders;
        this.credit = credit;
        this.contracts = contracts;
        this.calculator = calculator;
        this.tickets = tickets;
        this.images = images;
        this.subjects = subjects;
    }

    /** 不写订单，不占额度。报价有效期内也必须在提交时复核。 */
    @Transactional(readOnly = true)
    public OrderQuote quote(OrderIntention requested, String choice) {
        var buyer = buyers.findActiveBuyer(requested.buyerId());
        var club = subjects.select(buyer, requested.clubId(), false);
        var intent = requested.withClub(club == null ? null : club.clubId());
        var units = dictionaries.productUnits();
        var now = LocalDateTime.now(ZoneOffset.UTC);
        var facts = resolve(intent, buyer, club, choice, now, false, units);
        var pricing = facts.pricing();
        String selectedRevision = selectedRevision(intent, facts);
        var terms = facts.credit();
        var items = quotedItems(pricing, units);
        CreditContractPreview preview = null;
        String sealKey = null;
        Long orderId = terms == null ? null : ids.nextId();
        if (terms != null) {
            var text = contracts.preview(facts.template());
            if (text == null) {
                throw TradeError.CHECKOUT_CONTRACT_CHANGED.exception();
            }
            var parties = subjects.parties(buyer, facts.club(), terms.creditLimit(), false);
            if (parties != null) sealKey = text.sealFileKey();
            preview = CreditContractPreview.of(facts, text, now, orderId, parties, signingReady(), tickets, units);
        }
        var ticket = tickets.issue(intent, facts, now.toInstant(ZoneOffset.UTC), orderId,
                preview == null ? null : preview.agreementDigest(), selectedRevision);
        if (preview != null && sealKey != null && !sealKey.isBlank()) {
            preview = preview.withSealUrl(contractFiles.quoteSealUrl(sealKey, ticket.expiresAt()));
        }
        return new OrderQuote(ticket.token(), ticket.expiresAt(), items, pricing.goods(), pricing.discount(),
                pricing.freight(), pricing.payable(), intent.termCode(), terms == null ? null : terms.termName(),
                terms == null ? null : terms.days(), intent.settlementMode() == OrderSettlementMode.CREDIT, pricing.options(), List.of(),
                club == null ? null : Long.toString(club.clubId()), preview, intent.settlementMode(), pricing.rate());
    }

    private boolean signingReady() {
        return channel.ready() && archive.ready() && receipts.ready();
    }

    /** 仅对未成交、本会员的账期报价发起验证。服务端选择收件人。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ApprovalQuote checkApprovalQuote(OrderIntention requested, String quoteToken) {
        if (requested.settlementMode() != OrderSettlementMode.CREDIT) {
            throw TradeError.CASH_APPROVAL_NOT_NEEDED.exception();
        }
        return checkOpenQuote(requested, quoteToken).approval();
    }

    /** 仅重新签发已核验的原报价用章。不生成新预结算、订单号或短信授权。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String refreshQuoteSeal(OrderIntention requested, String quoteToken) {
        if (requested.settlementMode() != OrderSettlementMode.CREDIT) {
            throw TradeError.CHECKOUT_QUOTE_REQUIRED.exception();
        }
        var checked = checkOpenQuote(requested, quoteToken);
        if (checked.signing() == null) throw TradeError.CHECKOUT_QUOTE_REQUIRED.exception();
        String key = checked.signing().sealFileKey();
        if (key == null || key.isBlank()) return null;
        String url = contractFiles.quoteSealUrl(key, checked.approval().expiresAt());
        if (url == null) {
            throw new BizException(ErrorCode.OBJECT_STORAGE_UNAVAILABLE, "电子章暂不可用，请在原报价有效期内重试");
        }
        return url;
    }

    private record CheckedQuote(ApprovalQuote approval, SigningPage signing) {}

    private CheckedQuote checkOpenQuote(OrderIntention requested, String quoteToken) {
        var buyer = activeBuyer(requested.buyerId());
        var club = subjects.select(buyer, requested.clubId(), false);
        if (club == null) {
            throw TradeError.CREDIT_ROLE_FORBIDDEN.exception();
        }
        var intent = requested.withClub(club.clubId());
        var ticket = tickets.read(quoteToken, intent);
        if (orders.hasUsedQuote(buyer.userNo(), QuoteTickets.hash(quoteToken))) {
            throw TradeError.APPROVAL_QUOTE_SUBMITTED.exception();
        }
        var now = LocalDateTime.now(ZoneOffset.UTC);
        var facts = resolve(intent, buyer, club, ticket.selectionId(), now, false, ProductUnitLabels.CODES);
        verifyQuote(intent, ticket, facts);
        var signing = facts.credit() == null ? null : signingPage(facts, ticket, now, false);
        var approval = new ApprovalQuote(buyer.userNo(), club.clubCode(), club.clubId(), club.ownerPhone(), ticket.expiresAt());
        return new CheckedQuote(approval, signing);
    }

    private String selectedRevision(OrderIntention intent, CheckoutFacts facts) {
        if (intent.source() != CheckoutSource.CART) return null;
        String code = facts.club() == null ? null : facts.club().clubCode();
        var rows = orders.validateCart(facts.buyer().userNo(), code, facts.pricing().items());
        return tickets.digest(rows);
    }

    /** 验证负责人、签约前后与现金成交都复核实购行。成交时已锁定买家，与购物车写操作互斥。 */
    private void verifyQuote(OrderIntention intent, QuoteTicket ticket, CheckoutFacts facts) {
        tickets.verify(ticket, facts);
        if (intent.source() == CheckoutSource.CART
                && !selectedRevision(intent, facts).equals(ticket.selectedRevision())) {
            throw TradeError.CART_CHANGED.exception();
        }
    }

    private CheckoutBuyer activeBuyer(long id) {
        var buyer = buyers.lockActiveBuyer(id);
        if (buyer == null) throw TradeError.MEMBER_SESSION_CHANGED.exception();
        return buyer;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SubmittedOrder submissionResult(long buyerId, String key) {
        var buyer = activeBuyer(buyerId);
        var saved = orders.find(buyer.userNo(), tickets.digest(buyerId, key));
        if (saved == null) throw TradeError.SUBMISSION_RESULT_MISSING.exception();
        var receipt = saved.receipt();
        var agreement = receipt.settlementMode() == OrderSettlementMode.CREDIT
                ? contracts.forBuyer(receipt.orderNo(), saved.clubCode(), buyer.userNo()) : null;
        return result(receipt, true, agreement != null && agreement.signedSnapshot()).order();
    }

    private record SigningPage(CreditContractPreview preview, String sealFileKey, String userNo, long id,
                               CheckoutContracts.OrderParties parties) {}
    private record Step(CheckoutResult completed, SigningPage signing) {}

    private SigningPage signingPage(CheckoutFacts facts, QuoteTicket ticket, LocalDateTime now, boolean lock) {
        var text = contracts.preview(facts.template());
        if (text == null || ticket.orderId() == null) throw TradeError.CHECKOUT_QUOTE_REQUIRED.exception();
        // 正文与报价共用字典展示名，签约前有相关单位更名时要求重新阅读，现金提交无需读合同字典。
        var parties = subjects.parties(facts.buyer(), facts.club(), facts.credit().creditLimit(), lock);
        // 内部复核按原始对象键绑定签署内容，无需再次签发图片地址。
        var current = CreditContractPreview.of(facts, text, now, ticket.orderId(), parties,
                signingReady(), tickets, dictionaries.productUnits());
        if (!current.signable()) throw TradeError.SIGNING_BLOCKED.exception(current.signBlockReason());
        if (!current.agreementDigest().equals(ticket.agreementDigest())) {
            throw TradeError.SIGNING_AGREEMENT_CHANGED.exception();
        }
        return new SigningPage(current, text.sealFileKey(), facts.buyer().userNo(), ticket.orderId(), parties);
    }

    /** 现金单只进一次交易事务。账期先校验并归档，再锁定复核，避免持有数据库锁等待存储服务。 */
    public CheckoutResult submit(OrderIntention requested, String key, String token, String note, String approval,
            CreditSignature signature) {
        if (signature != null && requested.settlementMode() != OrderSettlementMode.CREDIT) {
            throw TradeError.CASH_SIGNATURE_FORBIDDEN.field("creditSignature");
        }
        var first = transaction.execute(tx -> process(requested, key, token, note, approval, signature, null));
        if (first.completed() != null) return first.completed();
        var page = first.signing();
        var preview = page.preview();
        var contractNo = ContractNumber.fromOrderId(page.id());
        var signedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        var files = archive.store(contractNo, preview.title(), preview.content(), requested.buyerId(), page.userNo(),
                signedAt, signature.signaturePngBase64(), page.sealFileKey());
        // afterCompletion 时连接尚未释放。只记录最终回滚，离开事务后再补偿私有对象。
        var rollback = new java.util.concurrent.atomic.AtomicBoolean();
        try {
            var result = transaction.execute(tx -> {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCompletion(int status) {
                        rollback.set(status == STATUS_ROLLED_BACK);
                    }
                });
                var signed = receipts.attest(contractNo, page.userNo(), preview, files, signedAt,
                        QuoteTickets.hash(approval), QuoteTickets.hash(token));
                return process(requested, key, token, note, approval, signature, signed).completed();
            });
            if (result.replayed()) archive.discard(contractNo, files);
            return result;
        } finally {
            // 提交结果不明必须保留原件。仅清理本次已确认无订单引用的独有对象。
            if (rollback.get()) archive.discard(contractNo, files);
        }
    }

    private String requestDigest(OrderIntention scope, String token, String note, String approval, CreditSignature signature) {
        return signature == null ? tickets.digest(scope, token, note, approval)
                : tickets.digest(scope, token, note, approval, signature.agreementDigest(),
                        QuoteTickets.hash(signature.signaturePngBase64()));
    }

    /** 同一买家先锁会员行。重试先核对原始摘要，已成功的请求不再调用归档服务。 */
    private Step process(OrderIntention requested, String key, String token, String note, String approval,
            CreditSignature signature, SignedCheckoutAgreement signed) {
        String requestKey = tickets.digest(requested.buyerId(), key);
        String tokenHash = QuoteTickets.hash(token);
        String approvalHash = approval == null ? null : QuoteTickets.hash(approval);
        var buyer = activeBuyer(requested.buyerId());
        var saved = orders.find(buyer.userNo(), requestKey);
        if (saved != null) {
            // 对原采购主体计算幂等摘要；俱乐部后来变更、地址删除或报价过期均不阻断重放。
            var replayScope = requested.clubId() == null ? requested.withClub(
                    saved.clubCode() == null ? null : customers.originalClubId(saved.clubCode())) : requested;
            if (!requestDigest(replayScope, tokenHash, note, approvalHash, signature).equals(saved.requestHash())) {
                throw TradeError.SUBMISSION_KEY_REUSED.exception();
            }
            return new Step(result(saved.receipt(), true, signature != null), null);
        }
        if (orders.hasUsedQuote(buyer.userNo(), tokenHash)) {
            throw TradeError.QUOTE_ALREADY_USED.exception();
        }
        var club = subjects.select(buyer, requested.clubId(), true);
        var intent = requested.withClub(club == null ? null : club.clubId());
        requireSettlement(intent, club);
        String requestHash = requestDigest(intent, tokenHash, note, approvalHash, signature);
        var ticket = tickets.read(token, intent);
        if (intent.settlementMode() == OrderSettlementMode.CASH && approval != null && !approval.isBlank()) {
            throw TradeError.CASH_APPROVAL_NOT_NEEDED.field("approvalToken");
        }
        if (intent.settlementMode() == OrderSettlementMode.CREDIT && (approval == null || approval.isBlank())) {
            throw TradeError.CHECKOUT_APPROVAL_REQUIRED.exception();
        }
        var now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        var facts = resolve(intent, buyer, club, ticket.selectionId(), now, true, ProductUnitLabels.CODES);
        verifyQuote(intent, ticket, facts);
        var prices = facts.pricing();
        CheckoutContracts.OrderParties parties = null;
        if (facts.credit() != null) {
            approvals.requireVerified(buyer.userNo(), club.clubCode(), club.ownerPhone(), tokenHash, approvalHash);
            var page = signingPage(facts, ticket, now, true);
            if (signature == null || !page.preview().agreementDigest().equals(signature.agreementDigest())) {
                throw TradeError.CHECKOUT_SIGNATURE_REQUIRED.exception();
            }
            if (signed == null) return new Step(null, page);
            parties = page.parties();
            if (!signed.content().equals(page.preview().content()) || !signed.signerUserNo().equals(buyer.userNo())) {
                throw TradeError.SIGNATURE_CHANGED.exception();
            }
        }
        LOG.info("下单复核通过 traceId={} 结算方式={} 货架数={} 赠品行数={} 应付={}",
                MDC.get("orderTraceId"), intent.settlementMode(), prices.items().size(), prices.gifts().size(), prices.payable());
        var address = facts.address();
        var snapshot = new OrderSubmissionAddress(address.addressId(), address.receiverName(), address.receiverPhone(),
                address.provinceCode(), address.cityCode(), address.districtCode(), address.detailAddress());
        var term = facts.credit();
        var draft = new OrderSubmissionDraft(intent.buyerId(), buyer.userNo(), intent.clubId(),
                club == null ? null : club.clubCode(), intent.settlementMode(), requestKey,
                requestHash, tokenHash, intent.termCode(), term == null ? null : term.days(), note, prices.goods(),
                prices.discount(), prices.freight(), prices.payable(), now,
                term == null ? now.plusMinutes(facts.policy().paymentTimeoutMinutes()) : null,
                facts.policy().policyVersionId(), facts.policy().policyVersion(), snapshot, prices.items(), prices.gifts(),
                club == null ? null : club.salesOwnerId(),
                prices.rate().compareTo(BigDecimal.ONE) == 0 ? null : prices.rate(), buyer.verifiedPhone(), ticket.orderId());
        // 账期报价已预留订单号。先落已签合同，再由交易模块锁定复核并建单，任何失败整体回滚。
        var dueDate = term == null ? null : CreditContractPreview.dueDate(now, term.days());
        if (term != null) {
            long id = ticket.orderId();
            contracts.createSigned(facts.template(), SalesOrderNumber.fromId(id), ContractNumber.fromOrderId(id),
                    club.clubCode(), prices.payable(), term.days(), dueDate, parties, signed);
        }
        var receipt = orders.create(draft);
        // 验证凭证、购物车扣减、额度、已签合同和放行共享同一提交点，任何环节失败均无建单副作用。
        if (term != null) {
            orders.bindApproval(receipt.orderNo(), buyer.userNo(), club.clubCode(), club.ownerPhone(), tokenHash, approvalHash);
        }
        if (intent.source() == CheckoutSource.CART) {
            orders.removeFromCart(buyer.userNo(), club == null ? null : club.clubCode(), prices.items());
        }
        // 到期日和合同共用一次北京时间换算。应收创建不代表到账、签约放行或财务核销。
        String receivableNo = receivables.open(receipt.orderNo(), draft.clubCode(), receipt.payableAmount(), dueDate);
        LOG.info("应收写入下单事务，订单号={}，应收号={}，金额={}，到期日={}",
                receipt.orderNo(), receivableNo, receipt.payableAmount(), dueDate);
        if (term != null) {
            credit.reserve(term, receipt.orderNo(), prices.payable());
            if (!release.releaseCredit(receipt.orderNo(), contractNumber(receipt))) {
                throw TradeError.CREDIT_RELEASE_FAILED.exception();
            }
        }
        // 仅新建现金单通知到期处理。重放分支已提前返回，回滚不会投递。
        if (receipt.settlementMode() == OrderSettlementMode.CASH) events.publishEvent(receipt);
        return new Step(result(receipt, false, signed != null), null);
    }

    private CheckoutFacts resolve(OrderIntention intent, CheckoutBuyer buyer, CheckoutClub club, String choice,
                                  LocalDateTime now, boolean lock, ProductUnitLabels units) {
        requireSettlement(intent, club);
        // 先锁主配置、再取各档位，顺序与后台保存一致，复核期间配置不可切换。
        var policy = subjects.policy(lock);
        if (intent.settlementMode() == OrderSettlementMode.CASH && !subjects.cashEnabled(lock)) {
            throw TradeError.CASH_PAYMENT_DISABLED.exception();
        }
        // 编号只取服务端已复核的主档，避免新订单再落成只能通过 ID 查询的历史单。
        if (buyer.userNo() == null || buyer.userNo().isBlank()
                || club != null && (club.clubCode() == null || club.clubCode().isBlank())) {
            throw TradeError.BUYER_REFERENCE_MISSING.exception();
        }
        if (intent.settlementMode() == OrderSettlementMode.CREDIT
                && (club.ownerPhone() == null || club.ownerPhone().isBlank())) {
            throw TradeError.CLUB_APPROVER_MISSING.exception();
        }
        var address = subjects.address(buyer, club, intent.addressId(), lock);
        if (address == null) {
            throw TradeError.ADDRESS_NOT_FOUND.exception();
        }
        var prices = calculator.calculate(intent, address.cityCode(), club == null ? null : club.levelDiscountRate(),
                policy.cashRate(), choice, now, lock, units);
        CreditConditions term = null;
        ContractTemplate template = null;
        if (intent.settlementMode() == OrderSettlementMode.CREDIT) {
            term = credit.conditions(club.clubCode(), intent.termCode(), lock);
            if (term == null || !term.termCode().equals(intent.termCode())) {
                throw TradeError.TERM_UNAVAILABLE.exception();
            }
            if (term.availableAmount().compareTo(prices.payable()) < 0) {
                throw TradeError.CREDIT_INSUFFICIENT.exception();
            }
            template = contracts.active(term.templateCode(), lock);
            if (template == null) {
                throw TradeError.TERM_CONTRACT_INACTIVE.exception();
            }
        }
        return new CheckoutFacts(buyer, club, address, prices, term, template, orders.paymentPolicy(now), policy.remindDays());
    }

    private static void requireSettlement(OrderIntention intent, CheckoutClub club) {
        if (intent.settlementMode() == OrderSettlementMode.CREDIT && (club == null || !club.creditAllowed() || !MiniCheckoutSubjects.creditRole(club.purchaseRole()))) {
            throw (club == null
                    ? TradeError.PERSONAL_CREDIT_FORBIDDEN : TradeError.CREDIT_ROLE_FORBIDDEN).exception();
        }
    }

    private List<QuotedItem> quotedItems(CheckoutPricing pricing, ProductUnitLabels units) {
        var items = new ArrayList<QuotedItem>();
        for (int i = 0; i < pricing.items().size(); i++) {
            var item = pricing.items().get(i);
            var offer = pricing.offers().get(i);
            String key = offer.coverFileKey();
            var cover = key == null ? null : new Image(key, images.publicImageUrl(key).orElse(null), 0);
            items.add(new QuotedItem(offer.offerId(), item.saleProductNo(), item.skuCode(), item.productName(),
                    item.skuSpec(), offer.categoryName(), cover,
                    CheckoutCalculator.unitName(offer.saleUnitMode(), offer.baseUnit(), units), item.saleQuantity(),
                    item.packQuantity(), item.quantity(), item.unitPrice(), item.lineDiscountAmount(),
                    item.linePayableAmount(), item.catalogVersion(), item.defaultWarehouseCode()));
        }
        return items;
    }

    private static String contractNumber(OrderSubmissionReceipt receipt) {
        return ContractNumber.fromOrderId(receipt.orderId());
    }

    private CheckoutResult result(OrderSubmissionReceipt receipt, boolean replayed, boolean signed) {
        var status = signed ? OrderFulfillmentStatus.PENDING_OUTBOUND : null;
        boolean cash = receipt.settlementMode() == OrderSettlementMode.CASH;
        var codes = orderReads.defaultWarehouses(List.of(receipt.orderNo())).stream()
                .map(OrderDefaultWarehouse::warehouseCode).toList();
        LOG.info("下单默认仓已确认 traceId={} 订单号={} 默认仓编码={} 幂等重放={}",
                MDC.get("orderTraceId"), receipt.orderNo(), codes, replayed);
        return new CheckoutResult(new SubmittedOrder(receipt.orderNo(), receipt.version(), receipt.pricingVersion(),
                status, status,
                OrderPaymentStatus.UNPAID, receipt.payableAmount(),
                cash ? receipt.paymentDeadlineAt().toInstant(ZoneOffset.UTC) : null, receipt.termCode(),
                cash ? null : contractNumber(receipt), cash ? CheckoutNextAction.PAY
                        : signed ? CheckoutNextAction.VIEW_ORDER : CheckoutNextAction.SIGN_CONTRACT,
                signed ? "RELEASED" : "PENDING", codes), replayed);
    }
}
