package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.CreditInbox.Progress;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 核销单、预占和账户均在同一事务内按批次处理。 */
@Mapper
interface CreditRepaymentMapper {
    /** @param orderNo 销售订单号
     * @param accountId 占额时的授信账户主键
     * @param clubCode 原预占关联的俱乐部编码。
     * @param reserved 原预占额
     * @param released 历次已释放额
     * @param status RESERVED 预占、PARTIAL_RELEASED 部分释放、RELEASED 全部释放 */
    record Reservation(String orderNo, long accountId, String clubCode, BigDecimal reserved, BigDecimal released, String status) {}

    /** @param id 授信账户主键
     * @param clubCode 归属俱乐部编码
     * @param used 当前已用额度 */
    record Account(long id, String clubCode, BigDecimal used) {}

    /** @param id 授信变动流水主键
     * @param accountId 原授信账户主键
     * @param clubCode 流水对应的俱乐部编码。
     * @param orderNo 销售订单号
     * @param receivableNo 结清的应收单号
     * @param delta 本次已用额变化，归还为负值
     * @param afterUsed 该笔释放后的已用余额 */
    record Movement(long id, long accountId, String clubCode, String orderNo, String receivableNo, BigDecimal delta, BigDecimal afterUsed) {}

    /** @param clubCode 授信账户唯一俱乐部编码
     * @param used 整批释放后的已用金额 */
    record Balance(String clubCode, BigDecimal used) {}

    List<Reservation> reservations(@Param("orders") List<String> orders);
    boolean hasReservationHistory(@Param("orders") List<String> orders);
    List<Account> accounts(@Param("clubs") List<String> clubs);
    int releaseAccounts(@Param("balances") List<Balance> balances, @Param("actor") Long actor);
    int closeReservations(@Param("rows") List<Movement> rows, @Param("actor") Long actor);
    int append(@Param("rows") List<Movement> rows, @Param("actor") Long actor);

    List<Progress> reminderProgress(@Param("orders") List<String> orders);
    int postReminder(@Param("id") long id, @Param("orderNo") String orderNo, @Param("club") String club,
                     @Param("node") String node, @Param("due") LocalDate due, @Param("unpaid") BigDecimal unpaid);
}
