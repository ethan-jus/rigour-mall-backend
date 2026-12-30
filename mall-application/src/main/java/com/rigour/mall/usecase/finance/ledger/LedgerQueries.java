package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.customer.api.OrderClubIdentity;
import com.rigour.mall.customer.api.OrderClubReads;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerHistoryLine;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
import com.rigour.mall.finance.api.ledger.OpenReceivable;
import com.rigour.mall.identity.api.OrderBuyerIdentity;
import com.rigour.mall.identity.api.OrderIdentityReads;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.LedgerPurchase;
import com.rigour.mall.supply.api.LedgerSupplier;
import com.rigour.mall.supply.api.LedgerSupplyReads;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderPaymentStage;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 跨域账款投影。按主键游标批查原单与主档，金额只取真实账款，不用当前商品价格推算。 */
@Service
public class LedgerQueries {
    private static final Logger LOG = LoggerFactory.getLogger(LedgerQueries.class);
    private static final int BATCH = 200;
    private final FinanceLedgers finance;
    private final LedgerSupplyReads supply;
    private final TradeOrderReads trade;
    private final OrderClubReads clubs;
    private final OrderIdentityReads buyers;
    private final StaffPlatform staff;
    private final LedgerEvidence evidence;
    private final ReceivableReturns returns;
    private final CreditEvidence contracts;

    LedgerQueries(FinanceLedgers finance, LedgerSupplyReads supply, TradeOrderReads trade, OrderClubReads clubs,
                  OrderIdentityReads buyers, StaffPlatform staff, LedgerEvidence evidence, ReceivableReturns returns,
                  CreditEvidence contracts) {
        this.finance = finance;
        this.supply = supply;
        this.trade = trade;
        this.clubs = clubs;
        this.buyers = buyers;
        this.staff = staff;
        this.evidence = evidence;
        this.returns = returns;
        this.contracts = contracts;
    }

    /** 应收列表与状态统计在同一只读快照内生成。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LedgerPage<ReceivableRow> receivables(Actor actor, LedgerFilter filter) {
        return scan(actor, filter, "receivables", rows -> receivableRows(actor, rows), null);
    }

    /** 应付列表只回传摘要，不读取凭证内容或签名。 */
    @Transactional(readOnly = true)
    public LedgerPage<PayableRow> payables(Actor actor, LedgerFilter filter) {
        return scan(actor, filter, "payables", rows -> payableRows(actor, rows), null);
    }

    /** 同一份账款的各批数据共用快照，完成工作簿数据采集后再写入网络响应。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public long exportReceivables(Actor actor, LedgerFilter filter, Consumer<ReceivableRow> sink) {
        return scan(actor, filter, "receivables", rows -> receivableRows(actor, rows), sink).total();
    }

    /** 导出复用列表筛选和权限范围。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public long exportPayables(Actor actor, LedgerFilter filter, Consumer<PayableRow> sink) {
        return scan(actor, filter, "payables", rows -> payableRows(actor, rows), sink).total();
    }

    private <T extends LedgerRow> LedgerPage<T> scan(Actor actor, LedgerFilter filter, String menu,
            Function<List<LedgerBalance>, List<T>> project,
            Consumer<T> sink) {
        LedgerPolicy.require(actor, menu, sink == null ? null : "export");
        String input = filter.keyword() == null ? "" : filter.keyword().strip();
        if (input.length() > 100) throw FinanceError.KEYWORD_TOO_LONG.field("keyword");
        // 先核对用户输入长度，避免大小写转换展开字符后误报超长。
        String keyword = input.toLowerCase(Locale.ROOT);
        if (filter.page() < 1) throw FinanceError.PAGE_INVALID.field("page");
        if (filter.size() < 1 || filter.size() > 100) throw FinanceError.PAGE_SIZE_INVALID.field("size");
        if (filter.payMode() != null && !List.of("", "CASH", "CREDIT").contains(filter.payMode())) {
            throw FinanceError.PAYMENT_MODE_INVALID.field("payMode");
        }
        if (filter.settlementMode() != null && filter.settlementMode().length() > 100) {
            throw FinanceError.SETTLEMENT_MODE_TOO_LONG.field("settlementMode");
        }
        String invoiceStatus = filter.invoiceStatus();
        boolean byInvoice = invoiceStatus != null && !invoiceStatus.isBlank();
        if (byInvoice && !List.of("PENDING", "ISSUED").contains(invoiceStatus)) {
            throw FinanceError.INVOICE_STATUS_INVALID.field("invoiceStatus");
        }
        LOG.info("查询账款，员工={}，菜单={}，状态={}，关键字长度={}，页码={}，每页={}，导出={}",
                actor.access().id(), menu, filter.status(), keyword.length(), filter.page(), filter.size(), sink != null);
        var totals = new LedgerTotals(filter.status());
        long offset = ((long) filter.page() - 1) * filter.size();
        boolean receivable = "receivables".equals(menu);
        // 默认查询和状态页签在库内分页，只有涉及跨模块字段的筛选和导出才遍历明细。
        if (sink == null && keyword.isEmpty() && (filter.payMode() == null || filter.payMode().isBlank())
                && (filter.settlementMode() == null || filter.settlementMode().isBlank())) {
            Boolean pendingInvoice = byInvoice ? "PENDING".equals(invoiceStatus) : null;
            // 进项票条件同时限制页签和卡片，按账款状态一次分组即可获得匹配总数及各状态金额。
            finance.groups(receivable, pendingInvoice).forEach(group -> totals.addGroup(group, receivable));
            long count = totals.count();
            if (receivable && count > 0 && filter.status() != LedgerStatus.CLOSED) {
                addOutstandingCredit(totals, filter.status());
            }
            List<T> items = offset >= count ? List.of()
                    : project.apply(finance.page(receivable, filter.status(), pendingInvoice, offset, filter.size()));
            LOG.info("账款分页结果，菜单={}，匹配笔数={}，当前页笔数={}", menu, count, items.size());
            return new LedgerPage<>(items, count, filter.page(), filter.size(), totals.summary());
        }
        var page = new ArrayList<T>(filter.size());
        long total = 0;
        // 应收排序依赖有效核销，固定一次主键顺序，明细仍分批读取。应付沿用主键游标。
        var ordered = receivable ? finance.orderedReceivableIds() : List.<Long>of();
        Long before = null;
        int start = 0;
        while (!receivable || start < ordered.size()) {
            var batch = receivable
                    ? finance.receivablesByIds(ordered.subList(start, Math.min(start + BATCH, ordered.size())))
                    : finance.payables(before, BATCH);
            if (batch.isEmpty()) {
                break;
            }
            for (var row : project.apply(batch)) {
                if (!matches(row, filter, keyword)) {
                    continue;
                }
                if (byInvoice && row instanceof PayableRow payable && !invoiceStatus.equals(payable.invoiceStatus().name())) {
                    continue;
                }
                // 先应用非页签筛选，再统计各状态笔数，只有当前状态命中的行参与卡片和分页。
                if (!totals.accept(row)) {
                    continue;
                }
                if (sink != null) {
                    sink.accept(row);
                } else if (total >= offset && page.size() < filter.size()) {
                    page.add(row);
                }
                total++;
            }
            if (batch.size() < BATCH) {
                break;
            }
            if (receivable) start += batch.size();
            else before = batch.getLast().id();
        }
        LOG.info("账款查询结果，菜单={}，匹配笔数={}，当前页笔数={}，导出={}", menu, total, page.size(), sink != null);
        return new LedgerPage<>(page, total, filter.page(), filter.size(), totals.summary());
    }

    private void addOutstandingCredit(LedgerTotals totals, LedgerStatus status) {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        Long before = null;
        while (true) {
            var batch = finance.outstanding(status, before, BATCH);
            if (batch.isEmpty()) return;
            var numbers = batch.stream().map(OpenReceivable::orderNo).toList();
            var heads = trade.heads(numbers).stream().collect(Collectors.toMap(OrderHead::orderNo, Function.identity()));
            var signed = contracts.load(heads.values(), false);
            for (var row : batch) {
                var order = heads.get(row.orderNo());
                if (order != null && order.settlementMode() == OrderSettlementMode.CREDIT) {
                    totals.addCredit(row, today, CreditEvidence.releasedCredit(order)
                            && CreditEvidence.matchesBill(order, row.clubCode(), row.originalAmount(), row.amount())
                            && CreditEvidence.warning(order, row.dueDate(), signed) == null);
                }
            }
            if (batch.size() < BATCH) return;
            before = batch.getLast().id();
        }
    }

    private static boolean matches(LedgerRow row, LedgerFilter filter, String keyword) {
        if (row instanceof ReceivableRow r) {
            return (filter.payMode() == null || filter.payMode().isBlank() || filter.payMode().equals(r.payMode()))
                    && contains(keyword, r.receivableNo(), r.orderNo(), r.clubName());
        }
        PayableRow p = (PayableRow) row;
        return (filter.settlementMode() == null || filter.settlementMode().isBlank()
                || filter.settlementMode().equals(p.settlementMode()))
                && contains(keyword, p.payableNo(), p.supplierName(), p.supplierShortName(), p.purchaseNo());
    }

    private static boolean contains(String keyword, String... values) {
        if (keyword.isBlank()) {
            return true;
        }
        for (String value : values) {
            if (value != null && value.toLowerCase(Locale.ROOT).contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private List<ReceivableRow> receivableRows(Actor actor, List<LedgerBalance> rows) {
        var numbers = rows.stream().map(LedgerBalance::orderNo).toList();
        var orders = trade.heads(numbers).stream().collect(Collectors.toMap(OrderHead::orderNo, Function.identity()));
        var payments = finance.collectionTransactions(numbers, false).stream().collect(Collectors.groupingBy(LedgerTransaction::orderNo));
        var users = orders.values().stream().map(OrderHead::userNo).filter(Objects::nonNull).distinct().toList();
        var codes = orders.values().stream().map(OrderHead::clubCode).filter(Objects::nonNull).distinct().toList();
        var names = users.isEmpty() ? Map.<String, OrderBuyerIdentity>of()
                : buyers.buyers(users).stream().collect(Collectors.toMap(OrderBuyerIdentity::userNo, Function.identity()));
        var clubsByCode = codes.isEmpty() ? Map.<String, OrderClubIdentity>of()
                : clubs.clubs(codes).stream().collect(Collectors.toMap(OrderClubIdentity::clubCode, Function.identity()));
        var signed = contracts.load(orders.values(), false);
        boolean canReceive = LedgerPolicy.granted(actor, "receivables.confirm")
                || LedgerPolicy.granted(actor, "receivables.batchConfirm");
        var pendingReturns = canReceive ? returns.pending(rows, orders) : Set.<String>of();
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        return rows.stream().map(row -> {
            OrderHead order = orders.get(row.orderNo());
            var user = order == null || order.userNo() == null ? null : names.get(order.userNo());
            var club = order == null || order.clubCode() == null ? null : clubsByCode.get(order.clubCode());
            var mode = order == null ? null : order.settlementMode().name();
            var matches = payments.getOrDefault(row.orderNo(), List.of());
            // 仅追溯已核销原单时，按原收款凭据定位到账明细。资金写入始终检查全部交易。
            boolean multiple = "CASH".equals(mode) && matches.size() > 1;
            if (multiple && row.receiptNo() != null) {
                matches = matches.stream().filter(tx -> Objects.equals(tx.transactionNo(), row.receiptTransactionNo())).toList();
            }
            String reason = LedgerPolicy.collectionBlockReason(row, order, matches);
            String contractWarning = CreditEvidence.warning(order, row.dueDate(), signed);
            if (reason == null) reason = contractWarning;
            boolean matched = reason == null || LedgerPolicy.cashMatched(row, order, matches);
            // 退货暂停人工认领，不抹去可核验的到账流水，也不改变待收余额和账龄。
            if (reason == null && pendingReturns.contains(row.orderNo())) {
                reason = ReceivableReturns.BLOCK_REASON;
            }
            boolean originalReceipt = row.receiptNo() != null && matches.size() == 1 && matches.getFirst().originalReceipt()
                    && LedgerPolicy.cashEvidence(row, order, matches)
                    && Objects.equals(row.receiptTransactionNo(), matches.getFirst().transactionNo());
            boolean cancelledReceipt = LedgerPolicy.cancelledCashReceipt(row, order, matches);
            var payment = (matched || originalReceipt || cancelledReceipt) && matches.size() == 1 ? matches.getFirst() : null;
            // 已结清的账期单不再可收款，展示已入账流水不改变任何确认条件。
            String transactionNo = payment == null ? null : payment.transactionNo();
            var transactionAmount = payment == null ? null : payment.amount();
            if ("CREDIT".equals(mode) && row.receiptTransactionNo() != null) {
                transactionNo = row.receiptTransactionNo();
                transactionAmount = row.paidAmount();
            }
            String warning = originalReceipt ? "原收款涉及退款，请核对退款进度与净收金额" : contractWarning;
            if (cancelledReceipt) warning = "订单已取消，展示原收款流水，请核对退款进度与净收金额";
            if (multiple) warning = "另有支付记录，请核对原收款及其他交易";
            if ("CASH".equals(mode) && row.paidAmount().signum() == 0 && payment == null
                    && (order.paidAt() != null || order.paymentStage() == OrderPaymentStage.RELEASED)) {
                warning = "订单已放行，缺少可核验的到账流水，请核对微信支付记录";
            }
            if (row.paidAmount().signum() > 0) {
                if (row.receiptNo() == null) {
                    warning = "无法唯一匹配全额收款单，请核对收款记录";
                } else if ("CREDIT".equals(mode) && "WECHAT".equals(row.receiptChannel())) {
                    // 已核销的账款不可再次收款，仍可按唯一匹配的微信凭据追溯商户支付流水。
                    if (!LedgerPolicy.creditPaymentMatches(order, row, matches,
                            matches.size() == 1 && matches.getFirst().originalReceipt())) {
                        warning = "账期微信到账与核销不一致，请核对原支付记录";
                    } else if (contractWarning == null && CreditEvidence.releasedCredit(order)
                            && CreditEvidence.matchesBill(order, row.clubCode(), row.originalAmount(), row.amount())) {
                        payment = matches.getFirst();
                    }
                } else if ("CASH".equals(mode) && !Objects.equals(row.receiptTransactionNo(), transactionNo)) {
                    warning = "缺少匹配的微信支付记录，请核对收款凭据";
                    transactionNo = null;
                    transactionAmount = null;
                    payment = null;
                }
            }
            if (warning == null && CreditEvidence.releasedCredit(order)
                    && !CreditEvidence.matchesBill(order, row.clubCode(), row.originalAmount(), row.amount())) {
                warning = "应收记录与原订单不一致";
            }
            int days = warning == null && CreditEvidence.releasedCredit(order) && row.dueDate() != null && LedgerPolicy.open(row)
                    ? (int) Math.max(0, ChronoUnit.DAYS.between(row.dueDate(), today)) : 0;
            return new ReceivableRow(row.accountNo(), row.orderNo(), club == null ? null : club.name(),
                    user == null ? null : user.displayName(), mode, days, transactionNo,
                    row.receiptNo(), payment == null ? null : payment.paymentTxnNo(), warning,
                    transactionAmount, row.amount(), row.paidAmount(), LedgerPolicy.unpaid(row),
                    row.dueDate(), row.status(), row.status() == LedgerStatus.OPEN ? null : utc(row.confirmedAt()),
                    row.version(), canReceive && reason == null,
                    canReceive ? reason : "无订单账款收款权限");
        }).toList();
    }

    private List<PayableRow> payableRows(Actor actor, List<LedgerBalance> rows) {
        var codes = rows.stream().map(LedgerBalance::supplierCode).distinct().toList();
        var receipts = rows.stream().map(LedgerBalance::purchaseNo).filter(Objects::nonNull).distinct().toList();
        var terms = finance.terms(rows.stream().map(LedgerBalance::accountNo).toList());
        var suppliers = supply.suppliers(codes).stream().collect(Collectors.toMap(LedgerSupplier::supplierCode, Function.identity()));
        var goods = receipts.isEmpty() ? Map.<String, List<LedgerPurchase>>of()
                : supply.purchases(receipts).stream().collect(Collectors.groupingBy(LedgerPurchase::receiptNo));
        return rows.stream().map(row -> {
            var supplier = suppliers.get(row.supplierCode());
            // 原始条件中的空税率或空票种也属于快照。只有未接收确认事件的旧账才读取供应商现值。
            var snapshot = terms.get(row.accountNo());
            String mode = snapshot != null ? snapshot.settlementMode() : supplier == null ? null : supplier.settlementMode();
            String tax = snapshot != null ? snapshot.taxRate() : supplier == null ? null : supplier.taxRate();
            String type = snapshot != null ? snapshot.invoiceType() : supplier == null ? null : supplier.invoiceType();
            String names = row.purchaseNo() == null ? null : goods.getOrDefault(row.purchaseNo(), List.of()).stream()
                    .filter(item -> item.supplierCode() == null || item.supplierCode().equals(row.supplierCode()))
                    .map(item -> item.productName() + " × " + item.quantity()).collect(Collectors.joining("、"));
            return new PayableRow(row.accountNo(), row.purchaseNo(), row.supplierCode(), supplier == null ? null : supplier.name(),
                    supplier == null ? null : supplier.shortName(), names, mode, tax, type,
                    row.invoiceStatus(), row.invoiceStatus() == InvoiceStatus.NOT_APPLIED ? null : row.accountNo(),
                    row.printedNo(), utc(row.invoiceIssuedAt()),
                    LedgerPolicy.granted(actor, "payables.supplement") && LedgerPolicy.supplementable(row),
                    row.amount(), row.paidAmount(), LedgerPolicy.unpaid(row), row.dueDate(), row.status(), utc(row.confirmedAt()),
                    row.version(), LedgerPolicy.granted(actor, "payables.confirm") && LedgerPolicy.open(row));
        }).toList();
    }

    /** 按应收编号回读原单和财务核销记录。 */
    @Transactional(readOnly = true)
    public LedgerDetail<ReceivableRow> receivable(Actor actor, String no) {
        LedgerPolicy.require(actor, "receivables", null);
        LOG.info("查看应收详情，员工={}，账款编号长度={}", actor.access().id(), no.length());
        LedgerBalance row = LedgerPolicy.existing(finance.receivable(no, false));
        var account = receivableRows(actor, List.of(row)).getFirst();
        String cashTxn = "CASH".equals(account.payMode()) ? account.transactionNo() : null;
        return new LedgerDetail<>(account, history(finance.receipts(no), cashTxn));
    }

    /** 按应付编号回读采购验收和实际付款记录。 */
    @Transactional(readOnly = true)
    public LedgerDetail<PayableRow> payable(Actor actor, String no) {
        LedgerPolicy.require(actor, "payables", null);
        LOG.info("查看应付详情，员工={}，账款编号长度={}", actor.access().id(), no.length());
        LedgerBalance row = LedgerPolicy.existing(finance.payable(no, false));
        return new LedgerDetail<>(payableRows(actor, List.of(row)).getFirst(), history(finance.payments(no), null));
    }

    /** 多张凭证图片只归并一次原流水，补传不产生新的资金变动。 */
    private List<LedgerEntry> history(List<LedgerHistoryLine> lines, String cashTxn) {
        var ids = lines.stream().flatMap(row -> Stream.of(row.operatorId(), row.supplementedBy()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        var names = ids.isEmpty() ? Map.<Long, String>of() : staff.displayNames(ids);
        Map<String, LedgerEntry> entries = new LinkedHashMap<>();
        for (var line : lines) {
            String number = line.voucherNo();
            String operator = line.operatorId() == null && cashTxn != null && cashTxn.equals(line.transactionNo())
                    ? "系统自动核销" : name(names, line.operatorId());
            entries.computeIfAbsent(number, ignored -> new LedgerEntry(number, line.transactionNo(), line.amount(),
                    utc(line.confirmedAt()), operator, false, new ArrayList<>()));
            var entry = line.supplementedAt() == null ? entries.get(number)
                    : entries.computeIfAbsent(number + "/" + line.supplementedAt(),
                            ignored -> new LedgerEntry(number, line.transactionNo(), null, utc(line.supplementedAt()),
                                    name(names, line.supplementedBy()), true, new ArrayList<>()));
            if (line.fileRef() != null) {
                entry.attachments().add(evidence.signed(line.fileRef()));
            }
        }
        LOG.info("账款详情返回，财务操作记录数={}", entries.size());
        return entries.values().stream().sorted(Comparator.comparing(LedgerEntry::confirmedAt).reversed()).toList();
    }

    private static String name(Map<Long, String> names, Long id) {
        return id == null ? null : names.get(id);
    }

    private static Instant utc(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }
}
