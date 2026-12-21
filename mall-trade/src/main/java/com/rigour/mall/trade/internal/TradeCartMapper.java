package com.rigour.mall.trade.internal;

import com.rigour.mall.trade.api.CartLine;
import com.rigour.mall.trade.api.TradeCart;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 与建单扣减共用 trade_cart_item，所有语句均带本人及主体范围。 */
@Mapper
interface TradeCartMapper extends TradeCart {
    @Override
    List<CartLine> items(@Param("userNo") String userNo, @Param("clubCode") String clubCode,
                         @Param("lock") boolean lock);

    @Override
    CartLine lockSku(@Param("userNo") String userNo, @Param("clubCode") String clubCode,
                     @Param("skuCode") String skuCode);

    @Override
    List<CartLine> lockItems(@Param("userNo") String userNo, @Param("clubCode") String clubCode,
                             @Param("itemIds") List<Long> itemIds);

    @Override
    int insert(@Param("userNo") String userNo, @Param("clubCode") String clubCode, @Param("line") CartLine line);

    @Override
    int update(@Param("userNo") String userNo, @Param("clubCode") String clubCode,
               @Param("lines") List<CartLine> lines);

    @Override
    int remove(@Param("userNo") String userNo, @Param("clubCode") String clubCode,
               @Param("itemId") long itemId, @Param("version") long version);

    @Override
    int clear(@Param("userNo") String userNo, @Param("clubCode") String clubCode);
}
