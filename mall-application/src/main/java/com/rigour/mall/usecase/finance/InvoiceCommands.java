package com.rigour.mall.usecase.finance;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.invoice.InvoiceMutation;
import com.rigour.mall.finance.api.invoice.InvoiceProfile;
import com.rigour.mall.finance.api.invoice.InvoiceRow;
import com.rigour.mall.finance.api.invoice.InvoiceSource;
import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.LedgerSupplyReads;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.media.UploadType;
import com.rigour.mall.usecase.trade.AdminOrderIdempotency;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/** 开票登记只接收已开具原件，不代替税务开票。文件网络传输在数据库事务外完成。 */
@Service
public class InvoiceCommands {
    private static final Logger LOG = LoggerFactory.getLogger(InvoiceCommands.class);
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final FinanceInvoices invoices;
    private final InvoiceEligibility eligibility;
    private final CheckoutBuyerReads buyers;
    private final FinanceLedgers ledgers;
    private final LedgerSupplyReads supply;
    private final SystemDictionaries dictionaries;
    private final AdminOrderIdempotency retries;
    private final StaffPlatform staff;
    private final IdGenerator ids;
    private final FinanceFiles files;
    private final TransactionTemplate tx;

    InvoiceCommands(FinanceInvoices invoices, InvoiceEligibility eligibility, CheckoutBuyerReads buyers,
                    FinanceLedgers ledgers, LedgerSupplyReads supply, SystemDictionaries dictionaries,
                    AdminOrderIdempotency retries, StaffPlatform staff, IdGenerator ids, FinanceFiles files,
                    PlatformTransactionManager transactions) {
        this.invoices = invoices;
        this.eligibility = eligibility;
        this.buyers = buyers;
        this.ledgers = ledgers;
        this.supply = supply;
        this.dictionaries = dictionaries;
        this.retries = retries;
        this.staff = staff;
        this.ids = ids;
        this.files = files;
        this.tx = new TransactionTemplate(transactions);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public InvoiceMutation apply(long buyerId, String key, List<String> orders, InvoiceProfile input) {
        var profile = InvoicePolicy.validate(input);
        String orderNo = InvoiceEligibility.singleOrder(orders);
        return tx.execute(status -> retries.run(buyerId, "MINI_INVOICE", key, List.of(List.of(orderNo), profile),
                InvoiceMutation.class, () -> {
                    InvoicePolicy.checkLengths(profile, null);
                    var buyer = buyers.findActiveBuyer(buyerId);
                    if (buyer == null) throw FinanceError.INVOICE_MEMBER_DISABLED.exception();
                    var head = eligibility.lock(orderNo, buyer.userNo());
                    String no = FinanceNumber.INVOICE_REQUEST.generate(ids.nextId());
                    var amount = eligibility.available(List.of(head), null).get(orderNo);
                    // 锁单及核对净额后复查，财务重开专用路径不再受理用户重复申请。
                    if (!invoices.reversedOrders(List.of(orderNo)).isEmpty()) {
                        throw FinanceError.INVOICE_REOPEN_BY_FINANCE.exception();
                    }
                    var allocation = new InvoiceAllocation(no, orderNo, amount);
                    invoices.apply(no, buyer.userNo(), head.clubCode(), profile, List.of(allocation), buyerId);
                    LOG.info("提交开票申请 用户={} 订单={} 票种={} 申请号={}", buyerId, orderNo, profile.invoiceType(), no);
                    return new InvoiceMutation(no);
                }));
    }

    public InvoiceMutation edit(Actor actor, String no, long version, InvoiceProfile data, String key) {
        InvoicePolicy.require(actor, "invoicePending.edit");
        var profile = InvoicePolicy.validate(data);
        if (profile.taxRate() != null && dictionaries.options(List.of("tax_rate")).get("tax_rate").stream()
                .noneMatch(v -> profile.taxRate().equals(v.code()))) throw FinanceError.INVOICE_TAX_RATE_INVALID.field("taxRate");
        return write(actor, no, "INV_EDIT", key, List.of(no, version, profile), () -> {
            var row = pending(no, version);
            InvoiceEligibility.requireSingleLink(row, invoices.allocations(List.of(no)));
            InvoicePolicy.checkLengths(profile, row);
            invoices.revise(row, profile, actor.access().id());
            return "编辑待开票资料";
        });
    }

    public InvoiceMutation cancel(Actor actor, String no, long version, String key) {
        InvoicePolicy.require(actor, "invoicePending.delete");
        return write(actor, no, "INV_CANCEL", key, List.of(no, version), () -> {
            var row = pending(no, version);
            invoices.cancel(row, actor.access().id());
            return "撤销开票申请";
        });
    }

    private InvoiceRow pending(String no, long version) {
        invoices.lock(no, version);
        var row = invoices.find(no);
        if (row == null || row.status() != InvoiceStatus.PENDING || row.payableNo() != null) {
            throw FinanceError.INVOICE_REQUEST_NOT_PENDING.exception();
        }
        return row;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public InvoiceMutation issue(Actor actor, String no, String key, MultipartFile file, long version,
                                 String number, String dateText) {
        InvoicePolicy.require(actor, "invoicePending.issue");
        // 从应付事实识别进项，不能信任前端传入的业务类型。重放也必须重新验权。
        if (ledgers.payable(no, false) != null) {
            return upload(actor, no, key, "INV_AP_ISSUE", file, version, number, dateText);
        }
        return upload(actor, no, key, "INV_ISSUE", file, version, number, dateText);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public InvoiceMutation supplier(Actor actor, String no, String key, MultipartFile file, long version,
                                    String number, String dateText) {
        InvoicePolicy.require(actor, "payables.invoice");
        return upload(actor, no, key, "INV_SUPPLIER", file, version, number, dateText);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public InvoiceMutation replace(Actor actor, String no, String key, MultipartFile file, long version,
                                   String number, String dateText) {
        InvoicePolicy.require(actor, "invoiceDone.replace");
        return upload(actor, no, key, "INV_REPLACE", file, version, number, dateText);
    }

    static InvoiceUpload checkUpload(String action, MultipartFile file, long version, String number, String dateText) {
        var type = "INV_SUPPLIER".equals(action) ? UploadType.validate(file, false) : UploadType.invoice(file);
        String invoiceNo = InvoicePolicy.clean(number, 100, "invoiceNo", "发票号码");
        LocalDate date;
        try {
            date = dateText == null || dateText.isBlank() ? null : LocalDate.parse(dateText);
        } catch (java.time.format.DateTimeParseException ex) {
            throw FinanceError.INVOICE_DATE_INVALID.field("issuedAt");
        }
        if (!type.displayName(file).toLowerCase(java.util.Locale.ROOT).endsWith("." + type.extension())
                && !(type == UploadType.JPEG && type.displayName(file).toLowerCase(java.util.Locale.ROOT).endsWith(".jpeg"))) {
            throw FinanceError.INVOICE_FILE_MISMATCH.field("file");
        }
        if (date != null && date.isAfter(LocalDate.now(ZONE))) throw FinanceError.INVOICE_DATE_FUTURE.field("issuedAt");
        if (type == UploadType.PDF) validatePdf(file);
        return new InvoiceUpload(invoiceNo, date, number != null, dateText != null,
                type.displayName(file), hash(file), version);
    }

    private InvoiceMutation upload(Actor actor, String no, String key, String action, MultipartFile file,
                                   long version, String number, String dateText) {
        var input = checkUpload(action, file, version, number, dateText);
        var request = List.of(no, input);
        int fileSize = Math.toIntExact(file.getSize());
        // 短事务只做幂等和业务预检。回滚占位并释放全部行锁后再传原件。
        var replay = tx.execute(status -> {
            status.setRollbackOnly();
            var prior = retries.replay(actor.access().id(), action, key, request, InvoiceMutation.class);
            if (prior == null) prepare(actor, no, action, input, fileSize);
            return prior;
        });
        if (replay != null) return replay;

        String ref = files.upload("invoice", file);
        var attached = new AtomicBoolean();
        boolean committed = false;
        try {
            var result = write(actor, no, action, key, request, () -> {
                // 上传期间可能已改版、退款、撤销或被同键请求抢先登记，必须按当前事实复核。
                String note = prepare(actor, no, action, input, fileSize).apply(ref);
                attached.set(true);
                return note;
            });
            committed = true;
            return result;
        } finally {
            if (!committed || !attached.get()) files.discard(ref);
        }
    }

    /** 预检与提交共享校验，只有最终加锁复核成功后才使用本次独立上传的文件键。 */
    private Function<String, String> prepare(Actor actor, String no, String action, InvoiceUpload input, int fileSize) {
        long user = actor.access().id();
        if ("INV_ISSUE".equals(action)) {
            var row = pending(no, input.version());
            var rows = eligibility.recheck(row);
            return ref -> {
                invoices.issue(row, rows, source(input, ref, fileSize, null), user);
                return "登记开票";
            };
        }
        boolean firstReceipt = "INV_AP_ISSUE".equals(action);
        var bill = ledgers.payable(no, true);
        if (bill == null) {
            if (firstReceipt || "INV_SUPPLIER".equals(action)) throw FinanceError.PAYABLE_NOT_FOUND.exception();
            invoices.lock(no, input.version());
        } else if (bill.status() == LedgerStatus.CLOSED) {
            throw FinanceError.PAYABLE_CLOSED.exception();
        } else if (bill.version() != input.version()) {
            throw FinanceError.PAYABLE_VERSION_CHANGED.exception();
        }
        var existing = invoices.find(no);
        // 待开票入口只做首次登记。旧页面、并发上传和其他入口抢先登记均不能变成换件。
        if (firstReceipt && (existing != null || bill.invoiceStatus() != InvoiceStatus.PENDING)) {
            throw FinanceError.INVOICE_UPDATED.exception();
        }
        if (existing != null && existing.status() == InvoiceStatus.ISSUED) {
            if (existing.version() != input.version()) throw FinanceError.INVOICE_UPDATED.exception();
            if (existing.payableNo() == null) {
                var original = InvoiceEligibility.requireSingleLink(existing, invoices.allocations(List.of(no)));
                invoices.verifyDocumentOrder(existing, original.orderNo());
            }
            return ref -> {
                invoices.replace(existing, source(input, ref, fileSize, existing), user);
                return "替换发票原件";
            };
        }
        if ((!firstReceipt && !"INV_SUPPLIER".equals(action)) || bill == null) throw FinanceError.INVOICE_ISSUED_NOT_FOUND.exception();
        var supplier = supply.suppliers(List.of(bill.supplierCode())).stream().findFirst()
                .orElseThrow(() -> FinanceError.INVOICE_SUPPLIER_MISSING.exception());
        var terms = ledgers.terms(List.of(bill.accountNo())).get(bill.accountNo());
        String raw = terms == null ? supplier.invoiceType() : terms.invoiceType();
        String type = raw == null || raw.isBlank() ? null : InvoicePolicy.supplierType(raw,
                dictionaries.options(List.of("invoice_type", "finance_invoice_type")));
        var profile = new InvoiceProfile(supplier.name(), null, null, type, terms == null ? supplier.taxRate() : terms.taxRate());
        return ref -> {
            invoices.supplier(no, input.version(), profile, source(input, ref, fileSize, null), user);
            return "登记供应商发票";
        };
    }

    /** 内部编号仅用于关联原件和订单。旧客户端换件未传字段时沿用原值，显式留空才清除。 */
    private InvoiceSource source(InvoiceUpload input, String ref, int fileSize, InvoiceRow previous) {
        String code = previous == null ? FinanceNumber.INVOICE.generate(ids.nextId()) : previous.invoiceNo();
        String printed = previous != null && !input.numberProvided() ? previous.printedNo() : input.invoiceNo();
        LocalDateTime issued = input.issuedAt() == null ? null
                : input.issuedAt().atStartOfDay(ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        if (previous != null && !input.dateProvided()) issued = previous.issuedAt();
        return new InvoiceSource(code, printed, issued, input.fileName(), ref, fileSize);
    }

    private InvoiceMutation write(Actor actor, String no, String action, String key, Object input, Supplier<String> run) {
        try {
            return tx.execute(status -> retries.run(actor.access().id(), action, key, input, InvoiceMutation.class, () -> {
                String note = run.get();
                staff.record(actor, "财务管理", note, no, true);
                LOG.info("发票经办 员工={} 操作={} 输入单号={} 输出申请号={}", actor.access().id(), note, no, no);
                return new InvoiceMutation(no);
            }));
        } catch (DuplicateKeyException e) {
            throw FinanceError.INVOICE_DUPLICATE.exception();
        }
    }

    /** 与原件选择器一致，在上传私桶及写库前拒绝版本头异常或缺少结束标记的截断文件。 */
    private static void validatePdf(MultipartFile file) {
        try (var input = file.getInputStream()) {
            String header = new String(input.readNBytes(8), StandardCharsets.ISO_8859_1);
            input.skipNBytes(Math.max(0, file.getSize() - 8 - 3072));
            String tail = new String(input.readNBytes(3072), StandardCharsets.ISO_8859_1);
            if (!header.matches("%PDF-[12]\\.[0-9]") || !tail.stripTrailing().endsWith("%%EOF")) {
                throw FinanceError.INVOICE_PDF_INCOMPLETE.field("file");
            }
        } catch (IOException e) {
            throw FinanceError.INVOICE_PDF_UNREADABLE.field("file");
        }
    }

    private static String hash(MultipartFile file) {
        try (var in = new DigestInputStream(file.getInputStream(), MessageDigest.getInstance("SHA-256"))) {
            in.transferTo(OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(in.getMessageDigest().digest());
        } catch (IOException | NoSuchAlgorithmException e) {
            throw FinanceError.INVOICE_FILE_INVALID.field("file");
        }
    }
}
