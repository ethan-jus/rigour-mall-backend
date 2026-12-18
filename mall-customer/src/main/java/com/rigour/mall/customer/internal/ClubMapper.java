package com.rigour.mall.customer.internal;

import com.rigour.mall.customer.api.ClubDirectory.ClubAfterSaleItem;
import com.rigour.mall.customer.api.ClubDirectory.ClubAttachmentItem;
import com.rigour.mall.customer.api.ClubDirectory.ClubItem;
import com.rigour.mall.customer.api.ClubDirectory.ClubLevelRuleItem;
import com.rigour.mall.customer.api.ClubDirectory.ClubManagerItem;
import com.rigour.mall.customer.api.ClubDirectory.ClubOption;
import com.rigour.mall.customer.api.ClubDirectory.ClubOrderItem;
import com.rigour.mall.customer.api.ClubDirectory.ClubSummary;
import java.math.BigDecimal;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface ClubMapper {
    List<String> existingCodes(@Param("codes") List<String> codes);

    List<ClubItem> selectPage(
            @Param("keyword") String keyword,
            @Param("levelCode") String levelCode,
            @Param("ordered") Boolean ordered,
            @Param("cityCode") String cityCode,
            @Param("status") String status,
            @Param("limit") int limit,
            @Param("offset") long offset);

    long countPage(
            @Param("keyword") String keyword,
            @Param("levelCode") String levelCode,
            @Param("ordered") Boolean ordered,
            @Param("cityCode") String cityCode,
            @Param("status") String status);

    ClubSummary selectSummary();

    List<ClubOption> selectOptions();

    ClubItem selectById(@Param("id") long id);

    boolean existsByCode(@Param("clubCode") String clubCode);

    boolean validRegion(@Param("province") String province, @Param("city") String city,
                        @Param("district") String district);

    String regionPrefix(@Param("province") String province, @Param("city") String city,
                        @Param("district") String district);

    long countOrders(@Param("clubCode") String clubCode);

    int insertClub(
            @Param("id") long id,
            @Param("clubCode") String clubCode,
            @Param("coordCode") String coordCode,
            @Param("name") String name,
            @Param("status") String status,
            @Param("levelCode") String levelCode,
            @Param("provinceCode") String provinceCode,
            @Param("cityCode") String cityCode,
            @Param("districtCode") String districtCode,
            @Param("detailAddress") String detailAddress,
            @Param("invoiceTitle") String invoiceTitle,
            @Param("taxNo") String taxNo,
            @Param("remark") String remark,
            @Param("operatorId") long operatorId);

    int updateClubByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("coordCode") String coordCode,
            @Param("name") String name,
            @Param("status") String status,
            @Param("levelCode") String levelCode,
            @Param("provinceCode") String provinceCode,
            @Param("cityCode") String cityCode,
            @Param("districtCode") String districtCode,
            @Param("detailAddress") String detailAddress,
            @Param("invoiceTitle") String invoiceTitle,
            @Param("taxNo") String taxNo,
            @Param("remark") String remark,
            @Param("operatorId") long operatorId);

    int updateStatusByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("status") String status,
            @Param("operatorId") long operatorId);

    int softDeleteByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("operatorId") long operatorId);

    List<ClubManagerItem> selectManagers(@Param("clubId") long clubId);

    boolean hasAssignedUsers(@Param("clubId") long clubId);

    List<ClubManagerItem> activeRoles(@Param("clubId") long clubId);

    void revokeRole(@Param("id") long id, @Param("operatorId") long operatorId);

    void updateRole(@Param("id") long id, @Param("type") String type, @Param("name") String name,
                    @Param("operatorId") long operatorId);

    void softDeleteRoles(@Param("clubId") long clubId, @Param("operatorId") long operatorId);

    void insertRole(
            @Param("id") long id,
            @Param("clubId") long clubId,
            @Param("roleType") String roleType,
            @Param("memberName") String memberName,
            @Param("memberPhone") String memberPhone,
            @Param("operatorId") long operatorId);

    List<ClubAttachmentItem> selectAttachments(@Param("clubId") long clubId);

    void softDeleteAttachments(@Param("clubId") long clubId, @Param("operatorId") long operatorId);

    void insertAttachment(
            @Param("id") long id,
            @Param("clubId") long clubId,
            @Param("category") String category,
            @Param("fileName") String fileName,
            @Param("fileKey") String fileKey,
            @Param("operatorId") long operatorId);

    void insertLevelChange(
            @Param("id") long id,
            @Param("clubId") long clubId,
            @Param("fromLevel") String fromLevel,
            @Param("toLevel") String toLevel,
            @Param("reason") String reason,
            @Param("snapshotAmount") BigDecimal snapshotAmount,
            @Param("operatorId") long operatorId);

    List<ClubOrderItem> selectOrders(@Param("clubCode") String clubCode, @Param("creditOnly") boolean creditOnly, @Param("offset") long offset);

    List<ClubAfterSaleItem> selectAfterSales(@Param("clubCode") String clubCode, @Param("offset") long offset);

    List<ClubLevelRuleItem> selectActiveLevelRules();

    List<ClubLevelProgress.Purchase> changedPurchases();

    List<ClubLevelRuleItem> lockEffectiveRules();

    int updateProgress(@Param("purchase") ClubLevelProgress.Purchase purchase, @Param("code") String code);

    void recordPromotion(@Param("id") long id, @Param("purchase") ClubLevelProgress.Purchase purchase,
            @Param("rule") ClubLevelRuleItem rule);

    void retireActiveLevelRules(@Param("operatorId") long operatorId);

    void insertLevelRule(
            @Param("id") long id,
            @Param("ruleVersion") String ruleVersion,
            @Param("levelCode") String levelCode,
            @Param("levelName") String levelName,
            @Param("minCompletedAmount") BigDecimal minCompletedAmount,
            @Param("discountRate") BigDecimal discountRate,
            @Param("operatorId") long operatorId);
}
