package com.rigour.mall.usecase.finance;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.InvoiceProfile;
import com.rigour.mall.finance.api.invoice.InvoiceQuery;
import com.rigour.mall.foundation.BizException;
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

    static String menu(InvoiceStatus stage) {
        if (stage == InvoiceStatus.ISSUED) return "invoiceDone";
        if (stage == InvoiceStatus.PENDING) return "invoicePending";
        throw BizException.badRequest("请选择待开票或已开票");
    }

    static boolean allowed(Actor actor, String code) {
        return actor.access().permissions().get(code) == Scope.ALL;
    }

    static void require(Actor actor, String code) {
        if (!allowed(actor, code) || !allowed(actor, code.split("[.]")[0])) {
            throw BizException.forbidden("没有对应的财务操作权限");
        }
    }

    static String clean(String raw, int max) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.strip();
        if (value.length() > max || value.codePoints().anyMatch(Character::isISOControl)) {
            throw BizException.badRequest("开票字段过长或含控制字符");
        }
        return value;
    }

    static InvoiceQuery filter(InvoiceStatus status, String keyword, String businessType, String invoiceType) {
        menu(status);
        var type = clean(invoiceType, 24);
        var business = clean(businessType, 32);
        if (type != null && !TYPES.contains(type)
                || business != null && !Set.of("MERCHANT_ORDER", "SUPPLIER_PAYABLE").contains(business)) {
            throw BizException.badRequest("业务类型或票种无效");
        }
        return new InvoiceQuery(status, clean(keyword, 128), business, type);
    }

    /** 供应商主档存本组编码。兼容直接存财务编码的旧档案，其他编码须在两组启用项间唯一匹配。 */
    static String supplierType(String raw, Map<String, List<DictOption>> options) {
        String code = raw.strip();
        var source = options.get("invoice_type").stream().filter(item -> code.equals(item.code())).findFirst();
        var matches = options.get("finance_invoice_type").stream()
                .filter(item -> code.equals(item.code()) || source.isPresent()
                        && (code.equals(item.label()) || source.get().label().equals(item.label())))
                .toList();
        if (matches.size() != 1 || !TYPES.contains(matches.getFirst().code())) {
            throw BizException.stateConflict("供应商票种无法唯一对应有效财务票种，请核对供应商档案和开票字典");
        }
        return matches.getFirst().code();
    }

    static InvoiceProfile validate(InvoiceProfile p) {
        var title = clean(p.title(), 128);
        var tax = clean(p.taxNo(), 64);
        var mail = clean(p.receiveEmail(), 128);
        if (title == null || p.invoiceType() == null || !TYPES.contains(p.invoiceType())) {
            throw BizException.badRequest("请填写抬头并选择有效票种");
        }
        if ("VAT_SPECIAL".equals(p.invoiceType()) && tax == null
                || tax != null && !tax.matches("[a-zA-Z0-9]{8,32}")) {
            throw BizException.badRequest("请核对纳税人识别号，专票不能为空");
        }
        if (mail != null && !mail.matches("[^\\s@]+@[^\\s@]+[.][^\\s@]+")) {
            throw BizException.badRequest("电子票接收邮箱格式错误");
        }
        return new InvoiceProfile(title, tax, mail, p.invoiceType(), clean(p.taxRate(), 32));
    }
}
