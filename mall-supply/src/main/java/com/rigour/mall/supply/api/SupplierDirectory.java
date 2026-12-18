package com.rigour.mall.supply.api;

import com.rigour.mall.foundation.PageResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 04 供应商管理公开契约（归属 mall-supply 模块）。
 */
public interface SupplierDirectory {
    enum CooperationStatus {
        PENDING_REVIEW,
        COOPERATING,
        PAUSED,
        TERMINATED
    }

    record SupplierContactItem(
            long id,
            String contactName,
            String contactType,
            String phone,
            String email,
            String position,
            boolean isDefault) {}

    record SupplierBankItem(
            long id,
            String accountName,
            String bankName,
            String accountNo,
            String branchName,
            String cnapsCode,
            boolean isDefault) {}

    record SupplierCertItem(
            long id,
            String certType,
            String certName,
            String certNo,
            String fileKey,
            LocalDate expiresOn) {}

    record SupplierOfferItem(
            long id,
            long spuId,
            Long skuId,
            String skuCode,
            String productCode,
            String productName,
            BigDecimal supplyPrice,
            String quoteUnit,
            int minOrderQty,
            int supplyCycleDays,
            LocalDate validFrom,
            LocalDate validTo,
            String remark,
            boolean enabled) {}

    record SupplierItem(
            long id,
            String supplierCode,
            String name,
            String shortName,
            String supplierType,
            String supplierLevel,
            String industry,
            String mainCategoryName,
            String mainCategoryCode,
            String sourceChannel,
            CooperationStatus cooperationStatus,
            boolean enabled,
            String creditCode,
            String registeredAddress,
            String provinceCode,
            String cityCode,
            String detailAddress,
            String legalPerson,
            String legalPhone,
            String settlementMode,
            int settlementDays,
            String invoiceType,
            String taxRate,
            String deliveryMode,
            Integer leadTimeDays,
            boolean ndaSigned,
            boolean qaSigned,
            String remark,
            long offerCount,
            long version,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            String creatorName,
            String updaterName) {}

    record SupplierDetail(
            SupplierItem supplier,
            List<SupplierContactItem> contacts,
            List<SupplierBankItem> bankAccounts,
            List<SupplierCertItem> certificates,
            List<SupplierOfferItem> offers) {}

    record SupplierSummary(long total, long cooperating, long stopped) {}

    record SupplierOption(long id, String supplierCode, String name, String shortName) {}

    record SupplierFilter(
            String keyword,
            String supplierType,
            CooperationStatus cooperationStatus,
            String supplierLevel,
            String mainCategoryName,
            String mainCategoryCode,
            Boolean enabled,
            int page,
            int size) {}

    record ContactInput(
            Long id,
            String contactName,
            String contactType,
            String phone,
            String email,
            String position,
            boolean isDefault) {}

    record BankInput(
            String accountName,
            String bankName,
            String accountNo,
            String branchName,
            String cnapsCode,
            boolean isDefault) {}

    record CertInput(
            Long id,
            String certType,
            String certName,
            String certNo,
            String fileKey,
            LocalDate expiresOn) {}

    record OfferInput(
            Long id,
            long spuId,
            Long skuId,
            BigDecimal supplyPrice,
            String quoteUnit,
            Integer minOrderQty,
            Integer supplyCycleDays,
            LocalDate validFrom,
            LocalDate validTo,
            String remark,
            Boolean enabled) {}

    record SupplierSaveCommand(
            String supplierCode,
            String name,
            String shortName,
            String supplierType,
            String supplierLevel,
            String industry,
            String mainCategoryName,
            String mainCategoryCode,
            String sourceChannel,
            CooperationStatus cooperationStatus,
            Boolean enabled,
            String creditCode,
            String registeredAddress,
            String provinceCode,
            String cityCode,
            String detailAddress,
            String legalPerson,
            String legalPhone,
            String settlementMode,
            Integer settlementDays,
            String invoiceType,
            String taxRate,
            String deliveryMode,
            Integer leadTimeDays,
            Boolean ndaSigned,
            Boolean qaSigned,
            String remark,
            List<ContactInput> contacts,
            List<BankInput> bankAccounts,
            List<CertInput> certificates,
            List<OfferInput> offers) {}

    PageResponse<SupplierItem> list(SupplierFilter filter);

    record ImportTarget(long id, String creditCode, long version) {}

    List<ImportTarget> importTargets(List<String> creditCodes);

    void updateImportedBasics(ImportTarget target, String name, String shortName, String address, long operatorId);

    SupplierSummary summary();

    List<SupplierOption> activeOptions();

    SupplierDetail get(long id);

    SupplierDetail create(SupplierSaveCommand command, long operatorId);

    SupplierDetail update(long id, long expectedVersion, SupplierSaveCommand command, long operatorId);

    SupplierItem updateStatus(
            long id,
            long expectedVersion,
            boolean enabled,
            long operatorId);

    void delete(long id, long expectedVersion, long operatorId);
}
