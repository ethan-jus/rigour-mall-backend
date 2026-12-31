package com.rigour.mall.finance.api.ledger;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 账款台账。调用者须先检查业务权限，所有锁定读取与写入须在同一事务中完成。 */
public interface FinanceLedgers {
    /** 仅由已校验操作权限与完整采购凭据的应用事务调用，不能用付款动作倒推应付。 */
    PurchaseSettlement.Result recognize(PurchaseSettlement input, long actor);

    /** 按账款状态汇总。应付的进项票条件与分页一致，空值不限。 */
    List<LedgerGroup> groups(boolean receivable, Boolean pendingInvoice);

    /** 只读取当前页，空状态表示全部。 */
    default List<LedgerBalance> page(boolean receivable, LedgerStatus status, long offset, int size) {
        return page(receivable, status, null, offset, size);
    }

    /** 只读取当前页。pendingInvoice 仅对应付生效，true 表示已明确待开且无有效进项票，false 表示已收，空值不限。 */
    List<LedgerBalance> page(boolean receivable, LedgerStatus status, Boolean pendingInvoice, long offset, int size);

    /** 按主键倒序分批读取符合状态筛选、未关闭且有余额的应收。 */
    List<OpenReceivable> outstanding(LedgerStatus status, Long before, int size);

    /** 按应收编号读取有效账款，不存在返回空。 */
    LedgerBalance receivable(String receivableNo, boolean lock);

    /** 按销售订单号定位唯一应收，不存在返回空。 */
    LedgerBalance receivableByOrder(String orderNo, boolean lock);

    /** 按应付编号读取有效账款，不存在返回空。 */
    LedgerBalance payable(String payableNo, boolean lock);

    /**
     * 上游取得明确待开凭据并校验权限后，在同一事务内按应付编号、供应商编码和账款版本标记。
     * 同一应付已标待开时重复通知不写入。归属不符、已关单、已收票或首次标记版本冲突均拒绝。
     * 只更新应付标记和审计字段，不生成申请、票据、付款或凭证。
     */
    void markInvoicePending(String payableNo, String supplierCode, long version, long actorId);

    /** 按已授权的应付编号批量读取原始条件，未收到确认事件的历史应付没有记录。 */
    Map<String, PayableTerms> terms(List<String> payableNos);

    /** 仅当实际有效收款核销覆盖净应收且账款已付清时返回真，交易放行不能替代财务确认。 */
    boolean confirmed(String receivableNo);

    /** 只用于确定订单锁顺序，锁定后必须再次读取账款核对。 */
    List<String> orderNumbers(List<String> receivableNos);

    /** 按账款编号批量锁定待核销的应收，同一事务内复核版本。 */
    List<LedgerBalance> lockReceivables(List<String> numbers);

    /** 仅查询已授权订单的全额有效收款，与开票核验共用同一判断，展示时不加锁。 */
    Map<String, LedgerBalance> confirmedByOrders(List<String> orderNos);

    /** 开票申请按销售订单号批量锁定已全额核销的应收。无有效核销的订单不在结果内。 */
    Map<String, LedgerBalance> lockByOrders(List<String> orderNos);

    /** 筛选和导出按最近有效确认时间（无则创建时间）、主键倒序获取应收主键，同一读快照内只排序一次。 */
    List<Long> orderedReceivableIds();

    /** 按排序时的主键顺序分批回读同一快照中的账款。 */
    List<LedgerBalance> receivablesByIds(List<Long> ids);

    /** 应付按最近有效付款时间（无则创建时间）、主键倒序，同一读快照只排序一次。 */
    List<Long> orderedPayableIds();

    /** 按已排定的应付主键顺序批量读取。 */
    List<LedgerBalance> payablesByIds(List<Long> ids);

    /** 补偿任务按到账时间和主键顺序查待核销的微信流水，锁单后仍需核验。 */
    List<CashPaymentCandidate> pendingCash(LocalDateTime since, CashPaymentCandidate after, int limit);

    /** 批量读取本次授权订单无退款、有流水号的成功支付。已入账的仅返回归属本单的有效核销。 */
    List<LedgerTransaction> transactions(List<String> orderNos, boolean lock);

    /** 账期收款核对保留异常交易，避免待对账和已退款的成功支付被当作没有线上流水。 */
    List<LedgerTransaction> collectionTransactions(List<String> orderNos, boolean lock);

    /** 按业务编号查看收款及凭证。 */
    List<LedgerHistoryLine> receipts(String receivableNo);

    /** 按业务编号查看付款及凭证。 */
    List<LedgerHistoryLine> payments(String payableNo);

    /** 收款、分配和应收核销同事务写入，版本或流水冲突则拒绝。 */
    void receive(List<LedgerPosting> postings);

    /** 供应商付款及其凭证同事务写入，版本或流水冲突则拒绝。 */
    void pay(LedgerPosting posting);

    /** 追加结清凭证，不改动结清金额或付款时间。 */
    void supplement(LedgerBalance balance, long actorId, List<LedgerVoucherFile> files);
}
