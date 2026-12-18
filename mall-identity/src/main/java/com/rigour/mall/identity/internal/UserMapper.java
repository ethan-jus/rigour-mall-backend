package com.rigour.mall.identity.internal;

import com.rigour.mall.identity.api.UserDirectory.UserAfterSaleItem;
import com.rigour.mall.identity.api.UserDirectory.UserBrowseLogItem;
import com.rigour.mall.identity.api.UserDirectory.UserItem;
import com.rigour.mall.identity.api.UserDirectory.UserOrderItem;
import com.rigour.mall.identity.api.UserDirectory.UserSummary;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface UserMapper {
    boolean hasDirectoryDeletedAt();

    List<UserItem> selectPage(
            @Param("keyword") String keyword,
            @Param("clubId") Long clubId,
            @Param("status") String status,
            @Param("regStart") LocalDateTime regStart,
            @Param("regEnd") LocalDateTime regEnd,
            @Param("limit") int limit,
            @Param("offset") long offset,
            @Param("directoryReady") boolean directoryReady);

    long countPage(
            @Param("keyword") String keyword,
            @Param("clubId") Long clubId,
            @Param("status") String status,
            @Param("regStart") LocalDateTime regStart,
            @Param("regEnd") LocalDateTime regEnd,
            @Param("directoryReady") boolean directoryReady);

    UserSummary selectSummary(@Param("since30Days") LocalDateTime since30Days,
            @Param("directoryReady") boolean directoryReady);

    UserItem selectById(@Param("id") long id,
            @Param("directoryReady") boolean directoryReady);

    Long enabledClub(@Param("id") long id);

    int updateByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("displayName") String displayName,
            @Param("primaryClubId") Long primaryClubId,
            @Param("status") String status,
            @Param("remark") String remark,
            @Param("operatorId") long operatorId,
            @Param("directoryReady") boolean directoryReady);

    int deleteByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("operatorId") long operatorId);

    int updateStatusByVersion(
            @Param("id") long id,
            @Param("expectedVersion") long expectedVersion,
            @Param("status") String status,
            @Param("operatorId") long operatorId,
            @Param("directoryReady") boolean directoryReady);

    List<UserBrowseLogItem> selectBrowseLogs(@Param("userId") long userId, @Param("offset") long offset);

    List<UserOrderItem> selectOrders(@Param("userNo") String userNo, @Param("creditOnly") boolean creditOnly, @Param("offset") long offset);

    List<UserAfterSaleItem> selectAfterSales(@Param("userNo") String userNo, @Param("offset") long offset);
}
