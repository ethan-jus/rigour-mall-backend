package com.rigour.mall.usecase.dictionary;

import com.rigour.mall.catalog.api.ProductDirectory.ProductDetail;
import com.rigour.mall.catalog.api.ProductDirectory.ProductSaveCommand;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierDetail;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierSaveCommand;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;

/** 新选项按当前字典校验，编辑时仅允许原档案、原明细保留历史值。 */
@Service
public class MasterDataOptions {
    private final SystemDictionaries dictionaries;

    public MasterDataOptions(SystemDictionaries dictionaries) {
        this.dictionaries = dictionaries;
    }

    private record Choices(Map<String, List<DictOption>> values) {
        DictOption check(String type, String label, String value, String previous) {
            if (value == null || value.isBlank() || value.equals(previous)) return null;
            return values.get(type).stream().filter(i -> i.code().equals(value.strip())).findFirst()
                    .orElseThrow(() -> BizException.badRequest(label + "不存在或已停用，请重新选择"));
        }
    }

    public void supplier(SupplierSaveCommand cmd, SupplierDetail saved) {
        var old = saved == null ? null : saved.supplier();
        if ((cmd.mainCategoryCode() == null || cmd.mainCategoryCode().isBlank())
                && cmd.mainCategoryName() != null && !cmd.mainCategoryName().isBlank()
                && (old == null || old.mainCategoryCode() != null || !cmd.mainCategoryName().equals(old.mainCategoryName()))) {
            throw BizException.badRequest("请从品类档案中选择主营供货品类");
        }
        var choices = new Choices(dictionaries.options(List.of("supplier_type", "supplier_industry", "supplier_level",
                "supplier_source", "settlement_mode", "invoice_type", "tax_rate", "delivery_mode",
                "supplier_contact_type", "supplier_cert_type")));
        choices.check("supplier_type", "供应商类型", cmd.supplierType(), old == null ? null : old.supplierType());
        choices.check("supplier_level", "供应商等级", cmd.supplierLevel(), old == null ? null : old.supplierLevel());
        choices.check("supplier_industry", "所属行业", cmd.industry(), old == null ? null : old.industry());
        choices.check("supplier_source", "供应商来源", cmd.sourceChannel(), old == null ? null : old.sourceChannel());
        choices.check("invoice_type", "开票类型", cmd.invoiceType(), old == null ? null : old.invoiceType());
        choices.check("tax_rate", "税率", cmd.taxRate(), old == null ? null : old.taxRate());
        choices.check("delivery_mode", "交付方式", cmd.deliveryMode(), old == null ? null : old.deliveryMode());
        boolean keepDays = old != null && Objects.equals(old.settlementDays(), cmd.settlementDays());
        var mode = choices.check("settlement_mode", "结算方式", cmd.settlementMode(), keepDays ? old.settlementMode() : null);
        if (mode != null && !Objects.equals(mode.days(), cmd.settlementDays())) {
            throw BizException.badRequest("账期天数与结算方式不符，请重新选择");
        }
        if ((cmd.settlementMode() == null || cmd.settlementMode().isBlank()) && cmd.settlementDays() != null
                && cmd.settlementDays() != 0 && !(keepDays && old.settlementMode() == null)) {
            throw BizException.badRequest("请先选择结算方式");
        }
        if (cmd.contacts() != null) {
            var previous = new HashMap<Long, String>();
            if (saved != null) saved.contacts().forEach(c -> previous.put(c.id(), c.contactType()));
            for (var c : cmd.contacts()) {
                if (c == null) throw BizException.badRequest("联系人信息不能为空");
                choices.check("supplier_contact_type", "联系人类型", c.contactType(), previous.remove(c.id()));
            }
        }
        if (cmd.certificates() != null) {
            var previous = new HashMap<Long, String>();
            if (saved != null) saved.certificates().forEach(c -> previous.put(c.id(), c.certType()));
            for (var c : cmd.certificates()) {
                if (c == null || c.certType() == null || c.certType().isBlank()) throw BizException.badRequest("请选择证照类型");
                choices.check("supplier_cert_type", "证照类型", c.certType(), previous.remove(c.id()));
            }
        }
    }

    public void product(ProductSaveCommand cmd, ProductDetail saved) {
        var old = saved == null ? null : saved.product();
        var choices = new Choices(dictionaries.options(List.of("product_unit", "product_aux_unit", "tax_rate", "sale_uom")));
        choices.check("product_unit", "主计量单位", cmd.unitName(), old == null ? null : old.unitName());
        choices.check("product_aux_unit", "辅助计量单位", cmd.auxUnitName(), old == null ? null : old.auxUnitName());
        choices.check("tax_rate", "税率", cmd.taxRate(), old == null ? null : old.taxRate());
        if (cmd.skus() == null || cmd.skus().isEmpty()) throw BizException.badRequest("请至少配置一条规格");
        for (var sku : cmd.skus()) {
            if (sku == null || sku.piecesPerBox() == null || sku.minSaleQty() == null
                    || sku.saleUom() == null || sku.saleUom().isBlank()) {
                throw BizException.badRequest("规格的箱装件数、起订量和销售方式不能为空");
            }
            choices.check("sale_uom", "销售方式", sku.saleUom(), null);
        }
    }
}
