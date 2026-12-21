package com.rigour.mall.credit.internal;

import java.math.BigDecimal;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 与还款流程采用相同的预占、账户加锁顺序。 */
@Mapper
interface ReturnCreditMapper {
    /** @param orderNo 销售订单编号
     * @param accountId 授信账户主键
     * @param clubCode 俱乐部编码
     * @param reserved 原占用额
     * @param released 已释放额
     * @param status 预占状态
     * @param used 当前账户已用总额 */
    record Reservation(String orderNo, long accountId, String clubCode, BigDecimal reserved, BigDecimal released,
                       String status, BigDecimal used) {}

    /** @param accountId 原授信账户主键
     * @param clubCode 原预占所属俱乐部编码。
     * @param orderNo 原销售单号
     * @param afterSaleNo 售后单号
     * @param delta 占额变动，退货为负值 */
    record Movement(long accountId, String clubCode, String orderNo, String afterSaleNo, BigDecimal delta) {}

    Reservation find(@Param("no") String no, @Param("lock") boolean lock);
    Movement previous(@Param("no") String afterSaleNo);
    int reduce(@Param("row") Reservation row, @Param("amount") BigDecimal amount);
    int adjust(@Param("row") Reservation row, @Param("amount") BigDecimal amount);
    int append(@Param("id") long id, @Param("movement") Movement movement, @Param("balance") BigDecimal balance);
}
