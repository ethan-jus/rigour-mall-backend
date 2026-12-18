package com.rigour.mall.supply.internal;

import com.rigour.mall.supply.api.SupplierDirectory.ImportTarget;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierBankItem;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierCertItem;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierContactItem;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierItem;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierOfferItem;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierOption;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierSummary;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface SupplierMapper {
    List<ImportTarget> selectImportTargets(
            @Param("codes") List<String> codes);

    int updateImportedBasics(@Param("id") long id, @Param("expectedVersion") long expectedVersion,
            @Param("credit") String credit, @Param("name") String name, @Param("shortName") String shortName,
            @Param("address") String address, @Param("operatorId") long operatorId);

    List<SupplierItem> selectPage(
            @Param("keyword") String keyword,
            @Param("supplierType") String supplierType,
            @Param("cooperationStatus") String cooperationStatus,
            @Param("supplierLevel") String supplierLevel,
            @Param("mainCategoryName") String mainCategoryName,
            @Param("mainCategoryCode") String mainCategoryCode,
            @Param("enabled") Boolean enabled,
            @Param("limit") int limit,
            @Param("offset") long offset);

    long countPage(
            @Param("keyword") String keyword,
            @Param("supplierType") String supplierType,
            @Param("cooperationStatus") String cooperationStatus,
            @Param("supplierLevel") String supplierLevel,
            @Param("mainCategoryName") String mainCategoryName,
            @Param("mainCategoryCode") String mainCategoryCode,
            @Param("enabled") Boolean enabled);

    SupplierSummary selectSummary();

    List<SupplierOption> selectActiveOptions();

    SupplierItem selectById(@Param("id") long id);

    boolean existsByCode(@Param("supplierCode") String supplierCode);

    int insertSupplier(
            @Param("id") long id,
            @Param("supplierCode") String supplierCode,
            @Param("name") String name,
            @Param("shortName") String shortName,
            @Param("supplierType") String supplierType,
            @Param("supplierLevel") String supplierLevel,
            @Param("industry") String industry,
            @Param("mainCategoryName") String mainCategoryName,
            @Param("mainCategoryCode") String mainCategoryCode,
            @Param("sourceChannel") String sourceChannel,
            @Param("cooperationStatus") String cooperationStatus,
            @Param("enabled") boolean enabled,
            @Param("creditCode") String creditCode,
            @Param("registeredAddress") String registeredAddress,
            @Param("provinceCode") String provinceCode,
            @Param("cityCode") String cityCode,
            @Param("detailAddress") String detailAddress,
            @Param("legalPerson") String legalPerson,
            @Param("legalPhone") String legalPhone,
            @Param("settlementMode") String settlementMode,
            @Param("settlementDays") int settlementDays,
            @Param("invoiceType") String invoiceType,
            @Param("taxRate") String taxRate,
            @Param("deliveryMode") String deliveryMode,
            @Param("leadTimeDays") Integer leadTimeDays,
            @Param("ndaSigned") boolean ndaSigned,
            @Param("qaSigned") boolean qaSigned,
            @Param("remark") String remark,
            @Param("operatorId") long operatorId);

    int updateSupplierByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("name") String name,
            @Param("shortName") String shortName,
            @Param("supplierType") String supplierType,
            @Param("supplierLevel") String supplierLevel,
            @Param("industry") String industry,
            @Param("mainCategoryName") String mainCategoryName,
            @Param("mainCategoryCode") String mainCategoryCode,
            @Param("sourceChannel") String sourceChannel,
            @Param("cooperationStatus") String cooperationStatus,
            @Param("enabled") boolean enabled,
            @Param("creditCode") String creditCode,
            @Param("registeredAddress") String registeredAddress,
            @Param("provinceCode") String provinceCode,
            @Param("cityCode") String cityCode,
            @Param("detailAddress") String detailAddress,
            @Param("legalPerson") String legalPerson,
            @Param("legalPhone") String legalPhone,
            @Param("settlementMode") String settlementMode,
            @Param("settlementDays") int settlementDays,
            @Param("invoiceType") String invoiceType,
            @Param("taxRate") String taxRate,
            @Param("deliveryMode") String deliveryMode,
            @Param("leadTimeDays") Integer leadTimeDays,
            @Param("ndaSigned") boolean ndaSigned,
            @Param("qaSigned") boolean qaSigned,
            @Param("remark") String remark,
            @Param("operatorId") long operatorId);

    int updateStatusByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("enabled") boolean enabled,
            @Param("operatorId") long operatorId);

    String lockSupplier(@Param("supplierId") long supplierId);

    boolean referenced(@Param("supplierId") long supplierId, @Param("code") String code);

    String categoryName(@Param("code") String code);

    String offerUnit(@Param("spuId") long spuId, @Param("skuId") Long skuId);

    void retireOffer(@Param("id") long id, @Param("operatorId") long operatorId);

    long countValidOffers(@Param("supplierId") long supplierId);

    int softDeleteSupplierByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("operatorId") long operatorId);

    List<SupplierContactItem> selectContacts(@Param("supplierId") long supplierId);

    List<SupplierBankItem> selectBankAccounts(@Param("supplierId") long supplierId);

    List<SupplierCertItem> selectCertificates(@Param("supplierId") long supplierId);

    List<SupplierOfferItem> selectOffers(@Param("supplierId") long supplierId);

    void softDeleteContacts(@Param("supplierId") long supplierId, @Param("operatorId") long operatorId);

    void softDeleteBanks(@Param("supplierId") long supplierId, @Param("operatorId") long operatorId);

    void softDeleteCerts(@Param("supplierId") long supplierId, @Param("operatorId") long operatorId);

    void softDeleteOffers(@Param("supplierId") long supplierId, @Param("operatorId") long operatorId);

    void insertContact(
            @Param("id") long id,
            @Param("supplierId") long supplierId,
            @Param("contactName") String contactName,
            @Param("contactType") String contactType,
            @Param("phone") String phone,
            @Param("email") String email,
            @Param("position") String position,
            @Param("isDefault") boolean isDefault,
            @Param("operatorId") long operatorId);

    void insertBankAccount(
            @Param("id") long id,
            @Param("supplierId") long supplierId,
            @Param("accountName") String accountName,
            @Param("bankName") String bankName,
            @Param("accountNo") String accountNo,
            @Param("branchName") String branchName,
            @Param("cnapsCode") String cnapsCode,
            @Param("isDefault") boolean isDefault,
            @Param("operatorId") long operatorId);

    void insertCertificate(
            @Param("id") long id,
            @Param("supplierId") long supplierId,
            @Param("certType") String certType,
            @Param("certName") String certName,
            @Param("certNo") String certNo,
            @Param("fileKey") String fileKey,
            @Param("expiresOn") LocalDate expiresOn,
            @Param("operatorId") long operatorId);

    void insertOffer(
            @Param("id") long id,
            @Param("supplierId") long supplierId,
            @Param("spuId") long spuId,
            @Param("skuId") Long skuId,
            @Param("supplyPrice") BigDecimal supplyPrice,
            @Param("quoteUnit") String quoteUnit,
            @Param("minOrderQty") int minOrderQty,
            @Param("supplyCycleDays") int supplyCycleDays,
            @Param("validFrom") LocalDate validFrom,
            @Param("validTo") LocalDate validTo,
            @Param("remark") String remark,
            @Param("enabled") boolean enabled,
            @Param("operatorId") long operatorId);
}
