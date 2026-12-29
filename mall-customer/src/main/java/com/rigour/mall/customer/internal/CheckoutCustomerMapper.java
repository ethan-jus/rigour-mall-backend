package com.rigour.mall.customer.internal;

import com.rigour.mall.customer.api.CheckoutAddress;
import com.rigour.mall.customer.api.CheckoutAddressOption;
import com.rigour.mall.customer.api.CheckoutClub;
import com.rigour.mall.customer.api.CheckoutClubOption;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 下单所用的客户域授权查询。 */
@Mapper
interface CheckoutCustomerMapper {
    CheckoutAddress personalAddress(@Param("userId") long userId, @Param("addressId") long addressId,
                                    @Param("lock") boolean lock);

    CheckoutClub club(@Param("userId") long userId, @Param("verifiedPhone") String verifiedPhone,
                      @Param("clubId") long clubId, @Param("lock") boolean lock);

    String purchaseName(@Param("userId") long userId, @Param("verifiedPhone") String verifiedPhone,
                        @Param("clubId") long clubId, @Param("lock") boolean lock);

    CheckoutAddress clubAddress(@Param("userId") long userId, @Param("verifiedPhone") String verifiedPhone,
                                @Param("clubId") long clubId, @Param("addressId") long addressId,
                                @Param("lock") boolean lock);

    CheckoutAddress clubProfileAddress(@Param("userId") long userId, @Param("verifiedPhone") String verifiedPhone,
                                       @Param("clubId") long clubId, @Param("lock") boolean lock);

    List<CheckoutClubOption> purchaseClubs(@Param("userId") long userId, @Param("verifiedPhone") String verifiedPhone);

    List<CheckoutAddressOption> personalAddresses(@Param("userId") long userId);

    List<CheckoutAddressOption> clubAddresses(@Param("userId") long userId, @Param("verifiedPhone") String verifiedPhone,
                                             @Param("clubId") long clubId);

    Long originalClubId(@Param("clubCode") String clubCode);

    String preferredMemberName(@Param("userId") long userId, @Param("verifiedPhone") String verifiedPhone);
}
