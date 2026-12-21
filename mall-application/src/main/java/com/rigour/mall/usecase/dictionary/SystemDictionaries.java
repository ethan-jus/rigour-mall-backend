package com.rigour.mall.usecase.dictionary;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** 后台字典查询。一次读取全部分组，不跨请求缓存，避免停用字典后仍参与展示。 */
@Service
public class SystemDictionaries {
    private static final String ACCOUNT_STATUS = "iam_account_status";

    public Map<String, String> accountStatusLabels() {
        return labels(List.of(ACCOUNT_STATUS)).get(ACCOUNT_STATUS);
    }

    /** 首页 Banner 的管理状态、展示阶段和跳转类型只用于后台展示。 */
    public static final List<String> BANNER_CODES = List.of(
            "operations_banner_status", "operations_banner_display_phase", "operations_banner_target_type");
    /** 首页公告的状态和展示阶段，与 Banner 同构。 */
    public static final List<String> NOTICE_CODES = List.of(
            "operations_notice_status", "operations_notice_display_phase");
    /** 首页热销的推荐模式、管理状态和展示阶段。 */
    public static final List<String> HOT_CODES = List.of(
            "operations_hot_mode", "operations_hot_status", "operations_hot_display_phase");
    /** 在售页面包含买赠活动，不复用主档启停状态。 */
    public static final List<String> LISTING_CODES = List.of(
            "catalog_listing_status", "catalog_listing_publishing_status", "catalog_listing_unit_mode",
            "catalog_listing_import_mode", "catalog_listing_duplicate_strategy", "catalog_promotion_status",
            "catalog_promotion_type", "catalog_promotion_enabled", "catalog_promotion_unit_mode");
    /** 订单页面使用的独立业务维度。 */
    public static final List<String> ORDER_CODES = List.of(
            "trade_order_status", "trade_order_pay_mode", "trade_order_payment_status", "trade_order_item_status",
            "trade_order_type", "trade_order_item_kind", "trade_order_node_status", "trade_order_sign_status",
            "trade_order_delivery_method", "trade_order_leg_type", "trade_order_shipment_status",
            "trade_order_financial_status", "trade_order_contract_status", "trade_order_refund_status",
            "trade_order_after_sale_status", "trade_order_after_sale_type", "trade_order_after_sale_stage",
            "trade_order_after_sale_result", "trade_order_discount_source", "trade_cash_rule_status",
            "trade_cash_region_mode", "trade_order_price_action", "trade_credit_rule_type",
            "trade_credit_risk_basis", "trade_contract_template_status", "trade_credit_due_status");
    /** 时间线事件仅供详情、历史日志使用，与页面的四种履约状态分开。 */
    private static final String ORDER_EVENT = "trade_order_event";
    /** 仅后台订单详情读取仓库进度，不扩充交易主状态。 */
    public static final String FULFILLMENT_STAGE = "trade_fulfillment_stage";
    /** 财务发票和订单开票摘要共享；与供应商的进项票类型独立。 */
    public static final List<String> INVOICE_CODES = List.of(
            "finance_invoice_status", "finance_invoice_type", "finance_invoice_document_type",
            "finance_invoice_business_type");
    /** 收付方向中文名称不同，分别授权与维护。 */
    public static final List<String> LEDGER_CODES = List.of("finance_receivable_status", "finance_payable_status");
    /** 会员档案使用原始交易单据编码，与订单页的展示投影分开。 */
    public static final List<String> MEMBER_CODES = List.of(
            "member_order_status", "member_payment_status", "member_sign_status",
            "member_after_sale_status", "member_after_sale_type");

    private static boolean orderDictionary(String code) {
        return ORDER_EVENT.equals(code) || FULFILLMENT_STAGE.equals(code) || ORDER_CODES.contains(code);
    }

    /** 流程编码由业务代码解释。在字典管理中只允许改名、修改说明和排序。 */
    static boolean fixed(String code) {
        return ACCOUNT_STATUS.equals(code) || BANNER_CODES.contains(code) || NOTICE_CODES.contains(code)
                || HOT_CODES.contains(code) || orderDictionary(code) || LISTING_CODES.contains(code)
                || INVOICE_CODES.contains(code) || LEDGER_CODES.contains(code) || MEMBER_CODES.contains(code);
    }

    /** 首页流程字典由迁移初始化，字典管理不得新建同名分组。 */
    public static boolean reserved(String code) {
        return BANNER_CODES.contains(code) || NOTICE_CODES.contains(code) || HOT_CODES.contains(code);
    }

    /** 管理需要对应菜单全局范围，会员记录额外只读票种和发票状态，不开放票据操作权限。 */
    static boolean visible(Actor actor, String code) {
        var access = actor.access().permissions();
        if (ACCOUNT_STATUS.equals(code)) return access.get("accounts") == Scope.ALL;
        if (BANNER_CODES.contains(code) || NOTICE_CODES.contains(code) || HOT_CODES.contains(code)) {
            return access.get("banners") == Scope.ALL;
        }
        if ("finance_receivable_status".equals(code)) return access.get("receivables") == Scope.ALL;
        if ("finance_payable_status".equals(code)) return access.get("payables") == Scope.ALL;
        if ("trade_order_pay_mode".equals(code) && access.get("receivables") == Scope.ALL) return true;
        if (orderDictionary(code) || "trade_credit_reminder".equals(code)) return access.get("orders") == Scope.ALL;
        if (LISTING_CODES.contains(code)) return access.get("onSale") == Scope.ALL;
        if (INVOICE_CODES.contains(code)) {
            return access.get("payables") == Scope.ALL || access.get("invoicePending") == Scope.ALL || access.get("invoiceDone") == Scope.ALL
                    || access.get("orders") == Scope.ALL;
        }
        return !MEMBER_CODES.contains(code) || memberAccess(actor);
    }

    private static boolean memberAccess(Actor actor) {
        var access = actor.access().permissions();
        return access.get("users") == Scope.ALL || access.get("clubs") == Scope.ALL;
    }

    /** 混合请求中的每个字典都要校验。 */
    public static boolean readable(Actor actor, String code) {
        if (ACCOUNT_STATUS.equals(code)) return actor.access().permissions().containsKey("accounts");
        return visible(actor, code) || (("finance_invoice_status".equals(code) || "finance_invoice_type".equals(code))
                && memberAccess(actor));
    }

    private final SystemDictMapper mapper;

    SystemDictionaries(SystemDictMapper mapper) {
        this.mapper = mapper;
    }

    /** 调用方先校验菜单权限。按请求顺序返回，停用、删除或不存在的分组返回空列表。 */
    public Map<String, List<DictOption>> options(List<String> codes) {
        return options(codes, false);
    }

    public Map<String, List<DictOption>> options(List<String> codes, boolean history) {
        Map<String, List<DictOption>> grouped = new LinkedHashMap<>();
        for (String code : codes) {
            grouped.put(code, new ArrayList<>());
        }
        for (var row : mapper.selectItems(codes, history)) {
            // MySQL 默认排序规则不区分大小写和重音。只返回精确请求并通过权限校验的分组。
            var group = grouped.get(row.dictCode());
            if (group != null) {
                group.add(new DictOption(row.itemCode(), row.itemLabel(), row.sortOrder(), row.enabled(), row.days()));
            }
        }
        return grouped;
    }

    /** 同一页或一次报价内的实购行、赠品和箱规共用一次主档字典查询。 */
    public ProductUnitLabels productUnits() {
        var units = labels(List.of("product_unit", "product_aux_unit"));
        return new ProductUnitLabels(units.get("product_unit"), units.get("product_aux_unit"));
    }

    /** 订单详情一次读取展示名称。主单位沿用商品主档，历史订单仍能显示停用的计量单位。 */
    public Map<String, Map<String, String>> orderDetailLabels() {
        return labels(List.of(ORDER_EVENT, FULFILLMENT_STAGE, "trade_order_status", "trade_order_payment_status", "trade_order_type",
                "trade_order_price_action", "trade_order_shipment_status", "finance_invoice_status",
                "product_unit", "product_aux_unit"));
    }

    /** 订单导出鉴权后调用一次，按类型编码、业务编码查展示名称。停用项不参与映射。 */
    public Map<String, Map<String, String>> orderLabels() {
        return labels(List.of("trade_order_status", "trade_order_pay_mode", "trade_order_payment_status",
                "trade_order_item_status", "trade_order_item_kind", "finance_invoice_status",
                "trade_order_discount_source", "trade_credit_due_status", "trade_credit_rule_type"));
    }

    /** 在售商品导入导出复用主档单位。停用单位仅用于历史回显，不参与售卖方式选择。 */
    public Map<String, Map<String, String>> listingLabels() {
        return labels(List.of("catalog_listing_status", "catalog_listing_publishing_status",
                "catalog_listing_unit_mode", "product_unit"));
    }

    private Map<String, Map<String, String>> labels(List<String> codes) {
        Map<String, Map<String, String>> labels = new LinkedHashMap<>();
        options(codes, codes.contains("product_unit")).forEach((type, options) -> {
            Map<String, String> names = new LinkedHashMap<>();
            for (var option : options) {
                if (option.enabled() || "product_unit".equals(type) || "product_aux_unit".equals(type)) {
                    names.put(option.code(), option.label());
                }
            }
            labels.put(type, names);
        });
        return labels;
    }
}
