package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.supply.api.SupplierDirectory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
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
                blankToNull(filter.mainCategoryCode()),
                filter.enabled(),
                size,
                offset);
        long total = mapper.countPage(
                blankToNull(filter.keyword()),
                blankToNull(filter.supplierType()),
                status,
                blankToNull(filter.supplierLevel()),
                blankToNull(filter.mainCategoryName()),
                blankToNull(filter.mainCategoryCode()),
                filter.enabled());
        return PageResponse.of(items, total, page, size);
    }

    @Override
    public List<ImportTarget> importTargets(List<String> creditCodes) {
        return creditCodes.isEmpty() ? List.of() : mapper.selectImportTargets(creditCodes);
    }

    @Override
    @Transactional
    public void updateImportedBasics(ImportTarget target, String name, String shortName, String address, long operatorId) {
        if (mapper.updateImportedBasics(target.id(), target.version(), target.creditCode(),
                requiredText(name, 128, "供应商全称"), requiredText(shortName, 64, "供应商简称"),
                optionalText(address, 255, "注册地址"), operatorId) != 1) {
            throw BizException.versionConflict("供应商资料已变更，请核对后重新导入");
        }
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
        checkFields(cmd);
        String name = requiredText(cmd.name(), 128, "供应商全称");
        long id = idGenerator.nextId();
        String code = resolveCode(cmd.supplierCode(), id);
        if (mapper.existsByCode(code)) {
            throw new BizException(ErrorCode.DUPLICATE_RESOURCE, "供应商编码已存在：" + code);
        }
        CooperationStatus status =
                cmd.cooperationStatus() == null ? CooperationStatus.PENDING_REVIEW : cmd.cooperationStatus();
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
                mainCategory(cmd),
                blankToNull(cmd.mainCategoryCode()),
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
        validateCooperation(id, status, cmd.creditCode(), cmd.shortName());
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
        checkFields(cmd);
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
                mainCategory(cmd),
                blankToNull(cmd.mainCategoryCode()),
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
            insertOffers(id, cmd.offers(), operatorId);
        }
        validateCooperation(id, status, cmd.creditCode(), cmd.shortName());
        return get(id);
    }

    @Override
    @Transactional
    public SupplierItem updateStatus(
            long id,
            long expectedVersion,
            boolean enabled,
            long operatorId) {
        if (expectedVersion < 1) {
            throw BizException.badRequest("请提供有效的记录版本号");
        }
        var existing = mapper.selectById(id);
        if (existing == null) {
            throw BizException.notFound("供应商不存在或已删除");
        }
        // 列表只切换启用标记。合作状态由编辑档案单独维护，旧客户端传入的状态不参与写入。
        if (enabled) validateCooperation(id, existing.cooperationStatus(), existing.creditCode(), existing.shortName());
        int updated = mapper.updateStatusByVersion(
                id, expectedVersion, enabled, operatorId);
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
        String code = mapper.lockSupplier(id);
        if (code == null) {
            throw BizException.notFound("供应商不存在或已删除");
        }
        if (mapper.referenced(id, code)) {
            throw BizException.stateConflict("供应商已关联品类、商品、采购或财务单据，请先处理关联或停用供应商");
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

    private static void checkFields(SupplierSaveCommand cmd) {
        String credit = blankToNull(cmd.creditCode());
        if (credit != null && !credit.matches("[A-Za-z0-9]{18}")) throw BizException.badRequest("信用代码须为 18 位字母或数字");
        String phone = blankToNull(cmd.legalPhone());
        if (phone != null && (!phone.matches("[+0-9() -]{6,24}") || phone.replaceAll("[^0-9]", "").length() < 6)) {
            throw BizException.badRequest("请填写有效的法人联系电话");
        }
        if (cmd.leadTimeDays() != null && cmd.leadTimeDays() > 365) throw BizException.badRequest("预估交期须为 0 至 365 天");
        if (cmd.contacts() != null && cmd.contacts().stream().filter(ContactInput::isDefault).count() > 1) {
            throw BizException.badRequest("仅可设置一个默认联系人");
        }
        if (cmd.bankAccounts() != null && cmd.bankAccounts().stream().filter(BankInput::isDefault).count() > 1) {
            throw BizException.badRequest("仅可设置一个默认结算账户");
        }
    }

    private void insertContacts(long supplierId, List<ContactInput> items, long operatorId) {
        for (var c : items) {
            String contactName = requiredText(c.contactName(), 80, "联系人姓名");
            String phone = requiredText(c.phone(), 24, "联系人手机号");
            if (!phone.matches("1[3-9][0-9]{9}")) throw BizException.badRequest("请填写有效的 11 位联系人手机号");
            String email = blankToNull(c.email());
            if (email != null && !email.matches("[^ @]+@[^ @.]+(?:[.][^ @.]+)+")) throw BizException.badRequest("联系人邮箱格式不正确");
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
            String account = requiredText(b.accountNo(), 64, "银行账号");
            if (!account.matches("[0-9]{6,64}")) throw BizException.badRequest("银行账号须为 6 至 64 位数字");
            if (blankToNull(b.cnapsCode()) != null && !b.cnapsCode().strip().matches("[0-9]{12}")) throw BizException.badRequest("联行号须为 12 位数字");
            mapper.insertBankAccount(
                    idGenerator.nextId(),
                    supplierId,
                    requiredText(b.accountName(), 128, "开户名称"),
                    requiredText(b.bankName(), 128, "开户银行"),
                    account,
                    optionalText(b.branchName(), 128, "开户支行"),
                    optionalText(b.cnapsCode(), 32, "联行号"),
                    b.isDefault(),
                    operatorId);
        }
    }

    private void insertCerts(long supplierId, List<CertInput> items, long operatorId) {
        for (var cert : items) {
            String certType = requiredText(cert.certType(), 32, "证照类型");
            String certName = requiredText(cert.certName(), 80, "证照名称");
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
        var previous = new HashMap<Long, SupplierOfferItem>();
        mapper.selectOffers(supplierId).forEach(o -> previous.put(o.id(), o));
        var seen = new HashSet<String>();
        var today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        for (var offer : items) {
            var old = previous.remove(offer.id());
            if (offer.id() != null && old == null) {
                throw BizException.badRequest("该报价不存在、重复或不属于当前供应商");
            }
            if (!seen.add(offer.spuId() + "/" + offer.skuId())) {
                throw BizException.badRequest("同一商品规格不能重复报价");
            }
            if (old != null && unchanged(old, offer)) {
                continue;
            }
            if (old != null) {
                if (!Objects.equals(old.skuId(), offer.skuId())) {
                    throw BizException.badRequest("不可变更已有报价的规格范围");
                }
                mapper.retireOffer(old.id(), operatorId);
            }
            if (offer.spuId() <= 0) {
                throw BizException.badRequest("可供应商品必须选择有效商品");
            }
            var unit = mapper.offerUnit(offer.spuId(), offer.skuId());
            if (unit == null || !unit.equals(offer.quoteUnit())) {
                throw BizException.badRequest("请选择有效商品及规格，报价单位须与商品主单位一致");
            }
            if (offer.validTo() == null || !offer.validTo().isAfter(today)
                    || offer.validFrom() != null && offer.validFrom().isAfter(offer.validTo())) {
                throw BizException.badRequest("报价到期日必须晚于今天，且不能早于生效日");
            }
            if (offer.supplyPrice() == null || offer.supplyPrice().compareTo(new BigDecimal("0.01")) < 0 || offer.supplyPrice().scale() > 2
                    || offer.supplyPrice().precision() - offer.supplyPrice().scale() > 16) {
                throw BizException.badRequest("供货单价须为正数，最多 16 位整数和 2 位小数");
            }
            int cycle = offer.supplyCycleDays() == null ? 0 : offer.supplyCycleDays();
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
                    offer.skuId(),
                    offer.supplyPrice(),
                    quoteUnit,
                    minQty,
                    cycle,
                    offer.validFrom(),
                    offer.validTo(),
                    optionalText(offer.remark(), 255, "可供商品备注"),
                    offer.enabled() == null || offer.enabled(),
                    operatorId);
        }
        for (var removed : previous.values()) {
            if (removed.skuId() != null && items.stream().anyMatch(row ->
                    row.id() == null && row.spuId() == removed.spuId() && row.skuId() == null)) {
                throw BizException.badRequest("不能将已有规格报价替换为整款报价，请刷新后保留原规格");
            }
            mapper.retireOffer(removed.id(), operatorId);
        }
    }

    private static boolean unchanged(SupplierOfferItem old, OfferInput row) {
        return old.spuId() == row.spuId() && Objects.equals(old.skuId(), row.skuId())
                && row.supplyPrice() != null && old.supplyPrice().compareTo(row.supplyPrice()) == 0
                && Objects.equals(old.quoteUnit(), row.quoteUnit())
                && Objects.equals(old.minOrderQty(), row.minOrderQty())
                && Objects.equals(old.supplyCycleDays(), row.supplyCycleDays())
                && Objects.equals(old.validFrom(), row.validFrom()) && Objects.equals(old.validTo(), row.validTo())
                && Objects.equals(old.remark(), blankToNull(row.remark())) && Objects.equals(old.enabled(), row.enabled());
    }

    private String mainCategory(SupplierSaveCommand cmd) {
        String code = blankToNull(cmd.mainCategoryCode());
        if (code == null) {
            return optionalText(cmd.mainCategoryName(), 80, "主营供货品类");
        }
        String name = mapper.categoryName(code);
        if (name == null) {
            throw BizException.badRequest("主营供货品类不存在");
        }
        return name;
    }

    private void validateCooperation(long id, CooperationStatus status, String credit, String shortName) {
        if (status == CooperationStatus.COOPERATING) {
            requiredText(shortName, 64, "供应商简称");
            if (credit == null || !credit.strip().matches("[A-Za-z0-9]{18}")) {
                throw BizException.badRequest("合作前请填写 18 位字母或数字的统一社会信用代码");
            }
            if (mapper.countValidOffers(id) == 0) {
                throw BizException.badRequest("合作前请至少维护一条有效报价");
            }
        }
    }

    private String resolveCode(String raw, long id) {
        String value = blankToNull(raw);
        if (value == null) {
            return "SUP" + id;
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
