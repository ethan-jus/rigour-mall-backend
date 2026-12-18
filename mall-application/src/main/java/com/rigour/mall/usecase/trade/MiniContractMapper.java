package com.rigour.mall.usecase.trade;

import com.rigour.mall.usecase.trade.view.MiniContractPage.Counts;
import com.rigour.mall.usecase.trade.view.MiniContractPage.Item;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 应用层批量只读视图；以已认证会员编号限制原订单和签署记录。 */
@Mapper
interface MiniContractMapper {
    Counts counts(@Param("userNo") String userNo, @Param("today") LocalDate today);
    List<Item> page(@Param("userNo") String userNo, @Param("today") LocalDate today, @Param("status") String status,
                    @Param("offset") long offset, @Param("size") int size);
}
