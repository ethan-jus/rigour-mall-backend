package com.rigour.mall.catalog.internal;

import com.rigour.mall.catalog.api.ProductDirectory;
import com.rigour.mall.catalog.api.dto.SaleableProductRow;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PageResponse;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseProductDirectory implements ProductDirectory {
    private static final Set<String> VALID_SALE_UOMS = Set.of("PIECE", "BOX");

    private final ProductMapper mapper;
    private final IdGenerator idGenerator;

    DatabaseProductDirectory(ProductMapper mapper, IdGenerator idGenerator) {
        this.mapper = mapper;
        this.idGenerator = idGenerator;
    }

    @Override
    public PageResponse<ProductItem> list(ProductFilter filter) {
        int page = Math.max(1, filter.page());
        int size = Math.min(100, Math.max(1, filter.size()));
        long offset = (long) (page - 1) * size;
        String status = filter.masterStatus() == null ? null : filter.masterStatus().name();
        var items = mapper.selectPage(
                blankToNull(filter.keyword()),
                filter.categoryId(),
                status,
                filter.supplierId(),
                filter.enabled(),
                size,
                offset);
        long total = mapper.countPage(
                blankToNull(filter.keyword()),
                filter.categoryId(),
                status,
                filter.supplierId(),
                filter.enabled());
        return PageResponse.of(items, total, page, size);
    }

    @Override
    public ProductSummary summary() {
        var result = mapper.selectSummary();
        return result == null ? new ProductSummary(0, 0, 0) : result;
    }

    @Override
    public List<Integer> existingImportRows(List<ImportKey> keys) {
        return keys.isEmpty() ? List.of() : mapper.existingImportRows(keys);
    }

    @Override
    public List<SimpleProductOption> simpleOptions() {
        return mapper.selectSimpleOptions();
    }

    @Override
    public List<SaleableProductRow> saleableOptions(boolean promotion) {
        return mapper.selectSaleableOptions(promotion);
    }

    @Override
    public ProductDetail get(long id) {
        var product = mapper.selectById(id);
        if (product == null) {
            throw BizException.notFound("商品主档不存在或已删除");
        }
        return new ProductDetail(product, mapper.selectAttributes(id), mapper.selectSkus(id));
    }

    @Override
    @Transactional
    public ProductDetail create(ProductSaveCommand cmd, long operatorId) {
        String name = requiredText(cmd.name(), 128, "商品名称");
        if (cmd.leadTimeDays() != null && (cmd.leadTimeDays() < 0 || cmd.leadTimeDays() > 365)) {
            throw BizException.badRequest("交货周期须为 0 至 365 天");
        }
        if (blankToNull(cmd.auxUnitName()) != null && cmd.boxRatio() == null) throw BizException.badRequest("请填写换算比例");
        if (!mapper.existsCategory(cmd.categoryId())) {
            throw BizException.badRequest("请选择已启用且已发布的品类");
        }
        if (cmd.skus() == null || cmd.skus().isEmpty()) {
            throw BizException.badRequest("请至少配置 1 条 SKU 规格");
        }
        long id = idGenerator.nextId();
        String code = resolveCode(cmd.code(), "SPU", id);
        if (mapper.existsByCode(code)) {
            throw new BizException(ErrorCode.DUPLICATE_RESOURCE, "商品编码已存在：" + code);
        }
        MasterStatus status = cmd.masterStatus() == null ? MasterStatus.DRAFT : cmd.masterStatus();
        boolean enabled = cmd.enabled() == null ? status == MasterStatus.ACTIVE : cmd.enabled();
        int boxRatio = normalizePositive(cmd.boxRatio(), 1, 10000, "箱规换算比例");
        String unitName = requiredText(cmd.unitName(), 32, "主计量单位");

        mapper.insertSpu(
                id,
                code,
                name,
                optionalText(cmd.shortName(), 80, "商品简称"),
                cmd.categoryId(),
                cmd.supplierId(),
                optionalText(cmd.brandName(), 80, "品牌名称"),
                optionalText(cmd.description(), 4000, "商品描述"),
                optionalText(cmd.imageKey(), 512, "商品主图"),
                unitName,
                optionalText(cmd.auxUnitName(), 32, "辅助计量单位"),
                boxRatio,
                optionalText(cmd.taxRate(), 16, "税率"),
                Boolean.TRUE.equals(cmd.needCert()),
                cmd.leadTimeDays(),
                optionalText(cmd.tags(), 255, "商品标签"),
                optionalText(cmd.remark(), 500, "备注"),
                status.name(),
                enabled,
                operatorId);

        saveAttributes(id, cmd.attributes(), operatorId);
        syncSkus(id, cmd.skus(), boxRatio, operatorId);
        var result = get(id);
        if (enabled && status == MasterStatus.ACTIVE && result.product().skuCount() == 0) {
            throw BizException.badRequest("可售商品至少需要一条启用规格");
        }
        return result;
    }

    @Override
    @Transactional
    public ProductDetail update(long id, long expectedVersion, ProductSaveCommand cmd, long operatorId) {
        if (expectedVersion < 1) {
            throw BizException.badRequest("请提供有效的记录版本号");
        }
        var existing = mapper.selectById(id);
        if (existing == null) {
            throw BizException.notFound("商品主档不存在或已删除");
        }
        String name = requiredText(cmd.name(), 128, "商品名称");
        if (cmd.leadTimeDays() != null && (cmd.leadTimeDays() < 0 || cmd.leadTimeDays() > 365)) {
            throw BizException.badRequest("交货周期须为 0 至 365 天");
        }
        if (blankToNull(cmd.auxUnitName()) != null && cmd.boxRatio() == null) throw BizException.badRequest("请填写换算比例");
        if (!mapper.existsCategory(cmd.categoryId())) {
            throw BizException.badRequest("请选择已启用且已发布的品类");
        }
        MasterStatus status = cmd.masterStatus() == null ? existing.masterStatus() : cmd.masterStatus();
        boolean enabled = cmd.enabled() == null ? existing.enabled() : cmd.enabled();
        int boxRatio = normalizePositive(cmd.boxRatio(), existing.boxRatio(), 10000, "箱规换算比例");
        String unitName = requiredText(cmd.unitName(), 32, "主计量单位");

        int updated = mapper.updateSpuByVersion(
                id,
                expectedVersion,
                name,
                optionalText(cmd.shortName(), 80, "商品简称"),
                cmd.categoryId(),
                cmd.supplierId(),
                optionalText(cmd.brandName(), 80, "品牌名称"),
                optionalText(cmd.description(), 4000, "商品描述"),
                optionalText(cmd.imageKey(), 512, "商品主图"),
                unitName,
                optionalText(cmd.auxUnitName(), 32, "辅助计量单位"),
                boxRatio,
                optionalText(cmd.taxRate(), 16, "税率"),
                Boolean.TRUE.equals(cmd.needCert()),
                cmd.leadTimeDays(),
                optionalText(cmd.tags(), 255, "商品标签"),
                optionalText(cmd.remark(), 500, "备注"),
                status.name(),
                enabled,
                operatorId);
        if (updated != 1) {
            throw BizException.versionConflict("商品主档已被其他同事修改，请刷新后重试");
        }
        if (cmd.attributes() != null) {
            mapper.deleteAttributesBySpu(id);
            saveAttributes(id, cmd.attributes(), operatorId);
        }
        if (cmd.skus() != null) {
            if (cmd.skus().isEmpty()) {
                throw BizException.badRequest("商品主档至少保留 1 条 SKU 规格");
            }
            syncSkus(id, cmd.skus(), boxRatio, operatorId);
        }
        var result = get(id);
        if (enabled && status == MasterStatus.ACTIVE && result.product().skuCount() == 0) {
            throw BizException.badRequest("可售商品至少需要一条启用规格");
        }
        return result;
    }

    @Override
    @Transactional
    public ProductItem updateStatus(
            long id,
            long expectedVersion,
            boolean enabled,
            MasterStatus masterStatus,
            long operatorId) {
        if (expectedVersion < 1) {
            throw BizException.badRequest("请提供有效的记录版本号");
        }
        var existing = mapper.selectById(id);
        if (existing == null) {
            throw BizException.notFound("商品主档不存在或已删除");
        }
        MasterStatus nextStatus = masterStatus == null ? existing.masterStatus() : masterStatus;
        if (enabled && nextStatus == MasterStatus.ACTIVE
                && (existing.skuCount() == 0 || !mapper.existsCategory(existing.categoryId()))) {
            throw BizException.badRequest("启用可售商品需要已发布的品类及有效规格");
        }
        int updated = mapper.updateSpuStatusByVersion(id, expectedVersion, enabled, nextStatus.name(), operatorId);
        if (updated != 1) {
            throw BizException.versionConflict("商品主档已被其他同事修改，请刷新后重试");
        }
        return mapper.selectById(id);
    }

    @Override
    @Transactional
    public void delete(long id, long expectedVersion, long operatorId) {
        if (expectedVersion < 1) {
            throw BizException.badRequest("请提供有效的记录版本号");
        }
        if (mapper.selectById(id) == null) {
            throw BizException.notFound("商品主档不存在或已删除");
        }
        if (mapper.countActiveListings(id) > 0) {
            throw BizException.stateConflict("该商品已关联在售发布记录，不允许删除，请先下架或停用");
        }
        int deleted = mapper.softDeleteSpuByVersion(id, expectedVersion, operatorId);
        if (deleted != 1) {
            throw BizException.versionConflict("商品主档已被其他同事修改，请刷新后重试");
        }
        mapper.disableAllSkusBySpu(id, operatorId);
    }

    private void saveAttributes(long spuId, List<AttributeInput> attributes, long operatorId) {
        if (attributes == null) {
            return;
        }
        int order = 0;
        for (var attr : attributes) {
            String attrName = blankToNull(attr.attrName());
            String attrValue = blankToNull(attr.attrValue());
            if (attrName == null || attrValue == null) {
                throw BizException.badRequest("请完整填写属性名称和属性值");
            }
            if (attrName.length() > 64 || attrValue.length() > 255) {
                throw BizException.badRequest("商品属性名称或属性值超长");
            }
            mapper.insertAttribute(
                    idGenerator.nextId(),
                    spuId,
                    attrName,
                    attrValue,
                    attr.showFront(),
                    attr.sortOrder() > 0 ? attr.sortOrder() : ++order * 10,
                    operatorId);
        }
    }

    private void syncSkus(long spuId, List<SkuInput> skus, int defaultBoxRatio, long operatorId) {
        List<Long> keepIds = new ArrayList<>();
        for (var sku : skus) {
            String specSummary = requiredText(sku.specSummary(), 255, "SKU 规格组合");
            BigDecimal basePrice = sku.basePrice();
            if (basePrice == null || basePrice.signum() <= 0 || basePrice.scale() > 2 || basePrice.precision() - basePrice.scale() > 16) {
                throw BizException.badRequest("SKU 售价须为正数，最多 16 位整数和 2 位小数");
            }
            if (sku.costPrice() != null && (sku.costPrice().signum() < 0 || sku.costPrice().scale() > 2 || sku.costPrice().precision() - sku.costPrice().scale() > 16)) {
                throw BizException.badRequest("SKU 成本价不能为负，最多 16 位整数和 2 位小数");
            }
            int piecesPerBox = normalizePositive(sku.piecesPerBox(), defaultBoxRatio, 10000, "每箱件数");
            String saleUom = normalizeSaleUom(sku.saleUom());
            int minSaleQty = normalizePositive(sku.minSaleQty(), 1, 10000, "最小起订量");
            String barcode = optionalText(sku.barcode(), 64, "商品条码");
            SkuStatus skuStatus = sku.status() == null ? SkuStatus.ENABLED : sku.status();

            if (sku.id() != null) {
                if (keepIds.contains(sku.id())) {
                    throw BizException.badRequest("请勿重复提交同一条规格");
                }
                int updated = mapper.updateSku(
                        sku.id(),
                        spuId,
                        specSummary,
                        basePrice,
                        sku.costPrice(),
                        piecesPerBox,
                        saleUom,
                        minSaleQty,
                        barcode,
                        skuStatus.name(),
                        operatorId);
                if (updated != 1) {
                    throw BizException.badRequest("规格不存在或不属于该商品，请刷新后重试");
                }
                keepIds.add(sku.id());
                continue;
            }
            long newSkuId = idGenerator.nextId();
            String skuCode = resolveCode(sku.skuCode(), "SKU", newSkuId);
            if (mapper.existsSkuCode(skuCode, null)) {
                throw new BizException(ErrorCode.DUPLICATE_RESOURCE, "SKU 编码已存在：" + skuCode);
            }
            mapper.insertSku(
                    newSkuId,
                    spuId,
                    skuCode,
                    specSummary,
                    basePrice,
                    sku.costPrice(),
                    piecesPerBox,
                    saleUom,
                    minSaleQty,
                    barcode,
                    skuStatus.name(),
                    operatorId);
            keepIds.add(newSkuId);
        }
        if (!keepIds.isEmpty()) {
            mapper.disableMissingSkus(spuId, keepIds, operatorId);
        }
    }

    private String resolveCode(String raw, String prefix, long id) {
        String value = blankToNull(raw);
        if (value == null) {
            return prefix + id;
        }
        String normalized = value.toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z0-9][A-Z0-9_-]{1,63}")) {
            throw BizException.badRequest(prefix + " 编码仅支持 2-64 位大写字母、数字、下划线或短横线");
        }
        return normalized;
    }

    private static String normalizeSaleUom(String raw) {
        String value = blankToNull(raw);
        if (value == null) {
            return "PIECE";
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if (!VALID_SALE_UOMS.contains(upper)) {
            throw BizException.badRequest("销售单位仅支持 PIECE 或 BOX");
        }
        return upper;
    }

    private static int normalizePositive(Integer value, int defaultValue, int max, String label) {
        int actual = value == null ? defaultValue : value;
        if (actual < 1 || actual > max) {
            throw BizException.badRequest(label + "必须在 1 至 " + max + " 之间");
        }
        return actual;
    }

    private static String requiredText(String raw, int max, String label) {
        String value = blankToNull(raw);
        if (value == null || value.length() > max) {
            throw BizException.badRequest(label + "不能为空且不能超过 " + max + " 个字符");
        }
        return value;
    }

    private static String optionalText(String raw, int max, String label) {
        String value = blankToNull(raw);
        if (value != null && value.length() > max) {
            throw BizException.badRequest(label + "不能超过 " + max + " 个字符");
        }
        return value;
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.strip();
    }
}
