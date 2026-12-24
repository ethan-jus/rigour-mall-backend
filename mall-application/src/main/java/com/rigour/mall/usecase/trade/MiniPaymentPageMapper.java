package com.rigour.mall.usecase.trade;

import com.rigour.mall.trade.api.MemberOrders;
import com.rigour.mall.trade.api.OrderPaymentCandidate;
import com.rigour.mall.trade.api.OrderReadFilters;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;

/** 会员交易只读投影。仅用于已通过本人或负责人鉴权的支付筛选，不作为放行、收款或开票依据。 */
@Mapper
interface MiniPaymentPageMapper {
    /**
     * @param userNo 本人编号，负责门店视角为空
     * @param clubs 已核验的门店编号，不接受客户端自行扩大范围
     * @param filters 订单及支付条件
     * @param today 北京时间业务日
     * @param offset 本页起始行
     * @param size 每页条数
     * @param remindThrough 汇总时按当前配置计算的临期截止日（含），普通分页不使用
     */
    record Query(String userNo, List<String> clubs, OrderReadFilters filters, LocalDate today, long offset, int size,
                 LocalDate remindThrough) {
        Query(String userNo, List<String> clubs, OrderReadFilters filters, LocalDate today, long offset, int size) {
            this(userNo, clubs, filters, today, offset, size, today);
        }
    }

    MiniCreditSummary creditSummary(Query query);

    long count(Query query);
    List<OrderPaymentCandidate> rows(Query query);

    /** 计数和数据使用同一只读事务与筛选条件，越界不读明细。 */
    default MemberOrders.CandidatePage page(Query query) {
        long total = count(query);
        return new MemberOrders.CandidatePage(total, query.offset() >= total ? List.of() : rows(query));
    }
}
