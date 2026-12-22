package com.rigour.mall.usecase.finance;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.InvoiceProfile;
import com.rigour.mall.finance.api.invoice.InvoiceQuery;
import com.rigour.mall.finance.api.invoice.InvoiceRow;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.usecase.dictionary.DictOption;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 列表、导出和单据操作共用财务权限及字段边界。 */
final class InvoicePolicy {
    private static final Set<String> TYPES = Set.of("VAT_NORMAL", "VAT_SPECIAL");

    private InvoicePolicy() {}

    static String nameOr(String name, String fallback) {
        return name == null || name.isBlank() ? fallback : name;
    }

    static String menu(InvoiceStatus stage) {
        if (stage == InvoiceStatus.ISSUED) return "invoiceDone";
        if (stage == InvoiceStatus.PENDING) return "invoicePending";
        throw FinanceError.INVOICE_STATUS_INVALID.field("status");
    }

    static boolean allowed(Actor actor, String code) {
        return actor.access().permissions().get(code) == Scope.ALL;
    }

    static void require(Actor actor, String code) {
        if (!allowed(actor, code) || !allowed(actor, code.split("[.]")[0])) {
            throw FinanceError.INVOICE_FORBIDDEN.exception();
        }
    }

    static String clean(String raw, int max, String field, String name) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.strip();
        if (value.length() > max || value.codePoints().anyMatch(Character::isISOControl)) {
            throw FinanceError.INVOICE_TEXT_INVALID.field(field,
                    FinanceError.INVOICE_TEXT_INVALID.detail().formatted(name, max));
        }
        return value;
    }

    static InvoiceQuery filter(InvoiceStatus status, String keyword, String businessType, String invoiceType) {
        menu(status);
        var type = clean(invoiceType, 24, "invoiceType", "发票类型");
        var business = clean(businessType, 32, "businessType", "业务类型");
        if (type != null && !TYPES.contains(type)) {
            throw FinanceError.INVOICE_TYPE_INVALID.field("invoiceType");
        }
        if (business != null && !Set.of("MERCHANT_ORDER", "SUPPLIER_PAYABLE").contains(business)) {
            throw FinanceError.INVOICE_BUSINESS_INVALID.field("businessType");
        }
        return new InvoiceQuery(status, clean(keyword, 128, "keyword", "搜索关键词"), business, type);
    }

    /** 供应商主档存本组编码。兼容直接存财务编码的旧档案，其他编码须在两组启用项间唯一匹配。 */
    static String supplierType(String raw, Map<String, List<DictOption>> options) {
        String result = supplierTypeIfMapped(raw, options);
        if (result == null) throw FinanceError.INVOICE_SUPPLIER_TYPE_INVALID.exception();
        return result;
    }

    /** 待收进项的旧票种无法唯一映射时仍展示应付，但不能按错误票种登记。 */
    static String supplierTypeIfMapped(String raw, Map<String, List<DictOption>> options) {
        String code = raw.strip();
        var source = options.get("invoice_type").stream().filter(item -> code.equals(item.code())).findFirst();
        var matches = options.get("finance_invoice_type").stream()
                .filter(item -> code.equals(item.code()) || source.isPresent()
                        && (code.equals(item.label()) || source.get().label().equals(item.label())))
                .toList();
        return matches.size() == 1 && TYPES.contains(matches.getFirst().code()) ? matches.getFirst().code() : null;
    }

    /** 老申请可原样保留较长字段。只对新值执行原型长度，并且在幂等回放之后检查。 */
    static void checkLengths(InvoiceProfile profile, InvoiceRow previous) {
        if (previous == null || !profile.title().equals(previous.title())) {
            clean(profile.title(), 100, "title", "发票抬头");
        }
        if (previous == null || !java.util.Objects.equals(profile.receiveEmail(), previous.receiveEmail())) {
            clean(profile.receiveEmail(), 120, "receiveEmail", "收票邮箱");
        }
    }

    static InvoiceProfile validate(InvoiceProfile p) {
        var title = clean(p.title(), 128, "title", "发票抬头");
        var tax = clean(p.taxNo(), 64, "taxNo", "纳税人识别号");
        var mail = clean(p.receiveEmail(), 128, "receiveEmail", "收票邮箱");
        if (title == null) throw FinanceError.INVOICE_TITLE_REQUIRED.field("title");
        if (p.invoiceType() == null || !TYPES.contains(p.invoiceType())) {
            throw FinanceError.INVOICE_TYPE_INVALID.field("invoiceType");
        }
        if ("VAT_SPECIAL".equals(p.invoiceType()) && tax == null) {
            throw FinanceError.INVOICE_TAX_NUMBER_REQUIRED.field("taxNo");
        }
        if (tax != null && !tax.matches("[a-zA-Z0-9]{8,32}")) {
            throw FinanceError.INVOICE_TAX_NUMBER_INVALID.field("taxNo");
        }
        if (mail != null && !mail.matches("[^\\s@]+@[^\\s@]+[.][^\\s@]+")) {
            throw FinanceError.INVOICE_EMAIL_INVALID.field("receiveEmail");
        }
        return new InvoiceProfile(title, tax, mail, p.invoiceType(), clean(p.taxRate(), 32, "taxRate", "税率"));
    }
}
