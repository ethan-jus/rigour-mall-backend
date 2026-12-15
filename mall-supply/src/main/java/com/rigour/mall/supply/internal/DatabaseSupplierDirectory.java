package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.supply.api.SupplierDirectory;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseSupplierDirectory implements SupplierDirectory {
    private final SupplierMapper mapper;
    private final IdGenerator idGenerator;

    DatabaseSupplierDirectory(SupplierMapper mapper, IdGenerator idGenerator) {
        this.mapper = mapper;
        this.idGenerator = idGenerator;
    }

    @Override
    public PageResponse<SupplierItem> list(SupplierFilter filter) {
        int page = Math.max(1, filter.page());
        int size = Math.min(100, Math.max(1, filter.size()));
        long offset = (long) (page - 1) * size;
        String status = filter.cooperationStatus() == null ? null : filter.cooperationStatus().name();
        var items = mapper.selectPage(
                blankToNull(filter.keyword()),
                blankToNull(filter.supplierType()),
                status,
                blankToNull(filter.supplierLevel()),
                blankToNull(filter.mainCategoryName()),
                filter.enabled(),
                size,
                offset);
        long total = mapper.countPage(
                blankToNull(filter.keyword()),
                blankToNull(filter.supplierType()),
                status,
                blankToNull(filter.supplierLevel()),
                blankToNull(filter.mainCategoryName()),
                filter.enabled());
        return PageResponse.of(items, total, page, size);
    }

    @Override
    public SupplierSummary summary() {
        var result = mapper.selectSummary();
        return result == null ? new SupplierSummary(0, 0, 0) : result;
    }

    @Override
    public List<SupplierOption> activeOptions() {
        return mapper.selectActiveOptions();
    }

    @Override
    public SupplierDetail get(long id) {
        var supplier = mapper.selectById(id);
        if (supplier == null) {
            throw BizException.notFound("供应商不存在或已删除");
        }
        return new SupplierDetail(
                supplier,
                mapper.selectContacts(id),
                mapper.selectBankAccounts(id),
                mapper.selectCertificates(id),
                mapper.selectOffers(id));
    }

    @Override
    @Transactional
    public SupplierDetail create(SupplierSaveCommand cmd, long operatorId) {
        String name = requiredText(cmd.name(), 128, "供应商全称");
        long id = idGenerator.nextId();
        String code = resolveCode(cmd.supplierCode(), id);
        if (mapper.existsByCode(code)) {
            throw new BizException(ErrorCode.DUPLICATE_RESOURCE, "供应商编码已存在：" + code);
        }
        CooperationStatus status =
                cmd.cooperationStatus() == null ? CooperationStatus.COOPERATING : cmd.cooperationStatus();
        boolean enabled = cmd.enabled() == null ? status == CooperationStatus.COOPERATING : cmd.enabled();
        int settlementDays = normalizeNonNegative(cmd.settlementDays(), "账期天数");
        Integer leadTimeDays =
                cmd.leadTimeDays() == null ? null : normalizeNonNegative(cmd.leadTimeDays(), "预估交期");

        mapper.insertSupplier(
                id,
                code,
                name,
                optionalText(cmd.shortName(), 64, "供应商简称"),
                optionalText(cmd.supplierType(), 32, "供应商类型"),
                optionalText(cmd.supplierLevel(), 32, "供应商等级"),
                optionalText(cmd.industry(), 64, "所属行业"),
                optionalText(cmd.mainCategoryName(), 80, "主营供货品类"),
                optionalText(cmd.sourceChannel(), 32, "供应商来源"),
                status.name(),
                enabled,
                optionalText(cmd.creditCode(), 64, "统一社会信用代码"),
                optionalText(cmd.registeredAddress(), 255, "注册地址"),
                optionalText(cmd.provinceCode(), 12, "省级区划码"),
                optionalText(cmd.cityCode(), 12, "市级区划码"),
                optionalText(cmd.detailAddress(), 255, "实际经营地址"),
                optionalText(cmd.legalPerson(), 80, "法人姓名"),
                optionalText(cmd.legalPhone(), 24, "法人联系电话"),
                optionalText(cmd.settlementMode(), 32, "结算方式"),
                settlementDays,
                optionalText(cmd.invoiceType(), 32, "开票类型"),
                optionalText(cmd.taxRate(), 16, "税率"),
                optionalText(cmd.deliveryMode(), 32, "交付方式"),
                leadTimeDays,
                Boolean.TRUE.equals(cmd.ndaSigned()),
                Boolean.TRUE.equals(cmd.qaSigned()),
                optionalText(cmd.remark(), 500, "备注"),
                operatorId);

        saveChildren(id, cmd, operatorId);
        return get(id);
    }

    @Override
    @Transactional
    public SupplierDetail update(long id, long expectedVersion, SupplierSaveCommand cmd, long operatorId) {
        if (expectedVersion < 1) {
            throw BizException.badRequest("请提供有效的记录版本号");
        }
        var existing = mapper.selectById(id);
        if (existing == null) {
            throw BizException.notFound("供应商不存在或已删除");
        }
        String name = requiredText(cmd.name(), 128, "供应商全称");
        CooperationStatus status =
                cmd.cooperationStatus() == null ? existing.cooperationStatus() : cmd.cooperationStatus();
        boolean enabled = cmd.enabled() == null ? existing.enabled() : cmd.enabled();
        int settlementDays = normalizeNonNegative(cmd.settlementDays(), "账期天数");
        Integer leadTimeDays =
                cmd.leadTimeDays() == null ? null : normalizeNonNegative(cmd.leadTimeDays(), "预估交期");

        int updated = mapper.updateSupplierByVersion(
                id,
                expectedVersion,
                name,
                optionalText(cmd.shortName(), 64, "供应商简称"),
                optionalText(cmd.supplierType(), 32, "供应商类型"),
                optionalText(cmd.supplierLevel(), 32, "供应商等级"),
                optionalText(cmd.industry(), 64, "所属行业"),
                optionalText(cmd.mainCategoryName(), 80, "主营供货品类"),
                optionalText(cmd.sourceChannel(), 32, "供应商来源"),
                status.name(),
                enabled,
                optionalText(cmd.creditCode(), 64, "统一社会信用代码"),
                optionalText(cmd.registeredAddress(), 255, "注册地址"),
                optionalText(cmd.provinceCode(), 12, "省级区划码"),
                optionalText(cmd.cityCode(), 12, "市级区划码"),
                optionalText(cmd.detailAddress(), 255, "实际经营地址"),
                optionalText(cmd.legalPerson(), 80, "法人姓名"),
                optionalText(cmd.legalPhone(), 24, "法人联系电话"),
                optionalText(cmd.settlementMode(), 32, "结算方式"),
                settlementDays,
                optionalText(cmd.invoiceType(), 32, "开票类型"),
                optionalText(cmd.taxRate(), 16, "税率"),
                optionalText(cmd.deliveryMode(), 32, "交付方式"),
                leadTimeDays,
                Boolean.TRUE.equals(cmd.ndaSigned()),
                Boolean.TRUE.equals(cmd.qaSigned()),
                optionalText(cmd.remark(), 500, "备注"),
                operatorId);
        if (updated != 1) {
            throw BizException.versionConflict("供应商档案已被其他同事修改，请刷新后重试");
        }
        if (cmd.contacts() != null) {
            mapper.softDeleteContacts(id, operatorId);
            insertContacts(id, cmd.contacts(), operatorId);
        }
        if (cmd.bankAccounts() != null) {
            mapper.softDeleteBanks(id, operatorId);
            insertBanks(id, cmd.bankAccounts(), operatorId);
        }
        if (cmd.certificates() != null) {
            mapper.softDeleteCerts(id, operatorId);
            insertCerts(id, cmd.certificates(), operatorId);
        }
        if (cmd.offers() != null) {
            mapper.softDeleteOffers(id, operatorId);
            insertOffers(id, cmd.offers(), operatorId);
        }
        return get(id);
    }

    @Override
    @Transactional
    public SupplierItem updateStatus(
            long id,
            long expectedVersion,
            boolean enabled,
            CooperationStatus cooperationStatus,
            long operatorId) {
        if (expectedVersion < 1) {
            throw BizException.badRequest("请提供有效的记录版本号");
        }
        var existing = mapper.selectById(id);
        if (existing == null) {
            throw BizException.notFound("供应商不存在或已删除");
        }
        CooperationStatus nextStatus =
                cooperationStatus == null ? existing.cooperationStatus() : cooperationStatus;
        int updated = mapper.updateStatusByVersion(
                id, expectedVersion, enabled, nextStatus.name(), operatorId);
        if (updated != 1) {
            throw BizException.versionConflict("供应商档案已被其他同事修改，请刷新后重试");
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
            throw BizException.notFound("供应商不存在或已删除");
        }
        if (mapper.countReferencedDeliveries(id) > 0) {
            throw BizException.stateConflict("该供应商已关联采购发货单据，不允许删除，可先停用或终止合作");
        }
        int deleted = mapper.softDeleteSupplierByVersion(id, expectedVersion, operatorId);
        if (deleted != 1) {
            throw BizException.versionConflict("供应商档案已被其他同事修改，请刷新后重试");
        }
        mapper.softDeleteContacts(id, operatorId);
        mapper.softDeleteBanks(id, operatorId);
        mapper.softDeleteCerts(id, operatorId);
        mapper.softDeleteOffers(id, operatorId);
    }

    private void saveChildren(long supplierId, SupplierSaveCommand cmd, long operatorId) {
        if (cmd.contacts() != null) {
            insertContacts(supplierId, cmd.contacts(), operatorId);
        }
        if (cmd.bankAccounts() != null) {
            insertBanks(supplierId, cmd.bankAccounts(), operatorId);
        }
        if (cmd.certificates() != null) {
            insertCerts(supplierId, cmd.certificates(), operatorId);
        }
        if (cmd.offers() != null) {
            insertOffers(supplierId, cmd.offers(), operatorId);
        }
    }

    private void insertContacts(long supplierId, List<ContactInput> items, long operatorId) {
        for (var c : items) {
            String contactName = requiredText(c.contactName(), 80, "联系人姓名");
            String phone = requiredText(c.phone(), 24, "联系人手机号");
            mapper.insertContact(
                    idGenerator.nextId(),
                    supplierId,
                    contactName,
                    optionalText(c.contactType(), 32, "联系人类型"),
                    phone,
                    optionalText(c.email(), 128, "电子邮箱"),
                    optionalText(c.position(), 64, "职位"),
                    c.isDefault(),
                    operatorId);
        }
    }

    private void insertBanks(long supplierId, List<BankInput> items, long operatorId) {
        for (var b : items) {
            mapper.insertBankAccount(
                    idGenerator.nextId(),
                    supplierId,
                    requiredText(b.accountName(), 128, "开户名称"),
                    requiredText(b.bankName(), 128, "开户银行"),
                    requiredText(b.accountNo(), 64, "银行账号"),
                    optionalText(b.branchName(), 128, "开户支行"),
                    optionalText(b.cnapsCode(), 32, "联行号"),
                    b.isDefault(),
                    operatorId);
        }
    }

    private void insertCerts(long supplierId, List<CertInput> items, long operatorId) {
        for (var cert : items) {
            String certType = optionalText(cert.certType(), 32, "证照类型");
            String certName = optionalText(cert.certName(), 80, "证照名称");
            if (certType == null) {
                certType = certName == null ? "LICENSE" : "OTHER";
            }
            mapper.insertCertificate(
                    idGenerator.nextId(),
                    supplierId,
                    certType,
                    certName,
                    optionalText(cert.certNo(), 64, "证照编号"),
                    optionalText(cert.fileKey(), 512, "证照文件Key"),
                    cert.expiresOn(),
                    operatorId);
        }
    }

    private void insertOffers(long supplierId, List<OfferInput> items, long operatorId) {
        var seenSpuIds = new HashSet<Long>();
        for (var offer : items) {
            if (offer.spuId() <= 0) {
                throw BizException.badRequest("可供应商品必须选择有效商品");
            }
            if (!seenSpuIds.add(offer.spuId())) {
                throw BizException.badRequest("可供应商品列表中存在重复商品，请合并后再保存");
            }
            if (offer.supplyPrice() == null || offer.supplyPrice().compareTo(BigDecimal.ZERO) <= 0) {
                throw BizException.badRequest("供货单价必须大于 0");
            }
            int cycle = offer.supplyCycleDays() == null ? 7 : offer.supplyCycleDays();
            if (cycle < 1 || cycle > 365) {
                throw BizException.badRequest("供货周期必须在 1 至 365 天之间");
            }
            int minQty = offer.minOrderQty() == null ? 1 : offer.minOrderQty();
            if (minQty < 1) {
                throw BizException.badRequest("最小起订量必须大于等于 1");
            }
            String quoteUnit = optionalText(offer.quoteUnit(), 32, "报价单位");
            mapper.insertOffer(
                    idGenerator.nextId(),
                    supplierId,
                    offer.spuId(),
                    offer.supplyPrice(),
                    quoteUnit == null ? "件" : quoteUnit,
                    minQty,
                    cycle,
                    offer.validFrom(),
                    offer.validTo(),
                    optionalText(offer.remark(), 255, "可供商品备注"),
                    offer.enabled() == null || offer.enabled(),
                    operatorId);
        }
    }

    private String resolveCode(String raw, long id) {
        String value = blankToNull(raw);
        if (value == null) {
            return "SUP" + String.format(Locale.ROOT, "%06d", Math.abs(id % 1_000_000L));
        }
        String normalized = value.toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z0-9][A-Z0-9_-]{1,63}")) {
            throw BizException.badRequest("供应商编码仅支持 2-64 位大写字母、数字、下划线或短横线");
        }
        return normalized;
    }

    private static int normalizeNonNegative(Integer value, String label) {
        if (value == null) {
            return 0;
        }
        if (value < 0 || value > 3650) {
            throw BizException.badRequest(label + "必须在 0 至 3650 之间");
        }
        return value;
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
