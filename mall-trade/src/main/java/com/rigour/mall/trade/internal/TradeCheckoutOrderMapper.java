package com.rigour.mall.trade.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rigour.mall.trade.api.CartLine;
import com.rigour.mall.trade.api.OrderSubmissionAddress;
import com.rigour.mall.trade.api.OrderSubmissionItem;
import com.rigour.mall.trade.api.TradePaymentPolicy;
import com.rigour.mall.trade.internal.model.CheckoutOrderGiftRow;
import com.rigour.mall.trade.internal.model.CheckoutOrderInsert;
import com.rigour.mall.trade.internal.model.CheckoutOrderItemRow;
import com.rigour.mall.trade.internal.model.CheckoutOrderReplayRow;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 小程序订单写入与请求重放。 */
@Mapper
interface TradeCheckoutOrderMapper extends BaseMapper<CheckoutOrderInsert> {
    CheckoutOrderReplayRow lockReplay(@Param("userNo") String userNo, @Param("requestKey") String requestKey);

    Long lockOrderByQuote(@Param("userNo") String userNo, @Param("quoteTokenHash") String quoteTokenHash);

    TradePaymentPolicy paymentPolicy(@Param("now") LocalDateTime now);

    /** 去重记录与订单同事务写入，首版付款期限用于重试时还原原结果。 */
    int insertSubmission(@Param("id") long id, @Param("orderNo") String orderNo,
                         @Param("key") String key, @Param("hash") String hash, @Param("quote") String quote,
                         @Param("deadline") LocalDateTime deadline, @Param("clubCashAmount") BigDecimal clubCashAmount);

    int insertAddress(@Param("id") long id, @Param("orderNo") String orderNo,
                      @Param("address") OrderSubmissionAddress address, @Param("createdAt") LocalDateTime createdAt);

    int insertInitialPrice(@Param("id") long id, @Param("orderNo") String orderNo, @Param("goodsAmount") BigDecimal goodsAmount,
                           @Param("discountRate") BigDecimal discountRate, @Param("payableAmount") BigDecimal payableAmount,
                           @Param("createdAt") LocalDateTime createdAt);

    int insertItems(@Param("orderNo") String orderNo, @Param("items") List<CheckoutOrderItemRow> items,
                    @Param("createdAt") LocalDateTime createdAt);

    int insertGifts(@Param("orderNo") String orderNo, @Param("gifts") List<CheckoutOrderGiftRow> gifts,
                    @Param("createdAt") LocalDateTime createdAt);

    int insertInitialStatus(@Param("id") long id, @Param("orderNo") String orderNo, @Param("buyerId") long buyerId,
                            @Param("status") String status, @Param("createdAt") LocalDateTime createdAt);

    int bindApproval(@Param("orderNo") String orderNo, @Param("userNo") String userNo, @Param("clubCode") String clubCode,
                     @Param("ownerPhone") String ownerPhone, @Param("quoteTokenHash") String quoteTokenHash,
                     @Param("approvalTokenHash") String approvalTokenHash, @Param("applicationNow") LocalDateTime applicationNow);

    List<CartLine> eligibleCartLines(@Param("userNo") String userNo, @Param("clubCode") String clubCode,
                                     @Param("items") List<OrderSubmissionItem> items);

    int deductCart(@Param("userNo") String userNo, @Param("clubCode") String clubCode,
                   @Param("items") List<OrderSubmissionItem> items);

    void deleteEmptyCartRows(@Param("userNo") String userNo, @Param("clubCode") String clubCode,
                             @Param("items") List<OrderSubmissionItem> items);
}
