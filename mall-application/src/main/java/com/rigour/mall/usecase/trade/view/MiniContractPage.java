package com.rigour.mall.usecase.trade.view;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** 本人合同清单。筛选后的总量和本人各状态数量使用同一事务快照。 */
public record MiniContractPage(
        @Schema(description = "当前页本人订单合同，按下单时间和订单主键倒序。") List<Item> items,
        @Schema(description = "当前筛选的总份数，超出最后一页仍返回。") long total,
        @Schema(description = "页码，从 1 开始。") int page,
        @Schema(description = "每页份数，1 至 100。") int size,
        @Schema(description = "本人全部合同统计，不受分页和当前状态筛选影响。") Counts counts) {

    /** 与小程序五个合同页签一一对应。 */
    @Schema(name = "MiniContractFilter")
    public enum Filter {
        /** 全部。 */
        ALL,
        /** 生效中。 */
        ACTIVE,
        /** 历史待签署。 */
        PENDING_SIGN,
        /** 已结清。 */
        SETTLED,
        /** 已到期。 */
        EXPIRED
    }

    /** 仅显示合同摘要。原件及正文由本人进入详情时独立鉴权。 */
    @Schema(name = "MiniContractItem")
    public record Item(
            @Schema(description = "绑定订单编号，供查询本人合同详情。") String orderNo,
            @Schema(description = "订单合同编号。") String contractNo,
            @Schema(description = "下单俱乐部编号。") String clubCode,
            @Schema(description = "签后快照标题，旧合同按原模板版本读取。") String title,
            @Schema(description = "ACTIVE 生效中、PENDING_SIGN 历史待签、SETTLED 已结清、EXPIRED 已到期、REVIEW 待核实。")
            String status,
            @Schema(description = "下单时约定的自然日数。") int creditDays,
            @Schema(description = "本单合同金额，元。") BigDecimal amount,
            @Schema(description = "合同原到期日（北京时间），缺失不重算。") LocalDate dueDate,
            @Schema(description = "实际签署时间（UTC），历史待签时为空。") Instant signedAt,
            @Schema(description = "签约时的本店合同额度，元。历史未留存时为空，不能用本单金额替代。") BigDecimal creditLimit) {}

    /** 每份合同仅计入一个状态；异常记录仅在全部页签显示。 */
    @Schema(name = "MiniContractCounts")
    public record Counts(
            @Schema(description = "总份数。") long all,
            @Schema(description = "生效中。") long active,
            @Schema(description = "历史待签署。") long pendingSign,
            @Schema(description = "已结清。") long settled,
            @Schema(description = "已到期且未结清。") long expired,
            @Schema(description = "待核实，包含原单、合同或应收信息不一致。") long review) {
        /** 返回当前页签的总份数。 */
        public long totalFor(Filter filter) {
            return switch (filter) {
                case ALL -> all;
                case ACTIVE -> active;
                case PENDING_SIGN -> pendingSign;
                case SETTLED -> settled;
                case EXPIRED -> expired;
            };
        }
    }
}
