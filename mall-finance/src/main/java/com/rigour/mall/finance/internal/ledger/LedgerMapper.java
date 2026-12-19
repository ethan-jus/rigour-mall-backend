package com.rigour.mall.finance.internal.ledger;

import com.rigour.mall.finance.api.ledger.CashPaymentCandidate;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerGroup;
import com.rigour.mall.finance.api.ledger.OpenReceivable;
import com.rigour.mall.finance.api.ledger.LedgerHistoryLine;
import com.rigour.mall.finance.api.ledger.LedgerPosting;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
import com.rigour.mall.finance.api.ledger.LedgerStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 账款读模型及带状态和版本条件的核销操作。 */
@Mapper
interface LedgerMapper {
    List<LedgerGroup> groups(@Param("receivable") boolean receivable, @Param("pendingInvoice") Boolean pendingInvoice);

    List<OpenReceivable> outstanding(@Param("status") LedgerStatus status, @Param("before") Long before,
                                     @Param("limit") int limit);

    List<LedgerBalance> receivables(@Param("numbers") List<String> numbers, @Param("orderNo") String orderNo,
                                    @Param("before") Long before, @Param("limit") int limit, @Param("lock") boolean lock,
                                    @Param("status") LedgerStatus status, @Param("offset") long offset);

    List<LedgerBalance> payables(@Param("number") String number, @Param("before") Long before,
                                 @Param("limit") int limit, @Param("lock") boolean lock,
                                 @Param("status") LedgerStatus status, @Param("pendingInvoice") Boolean pendingInvoice,
                                 @Param("offset") long offset);

    List<LedgerBalance> confirmedOrders(@Param("orderNos") List<String> orderNos, @Param("lock") boolean lock);

    boolean confirmed(@Param("number") String number);

    List<CashPaymentCandidate> pendingCash(@Param("since") LocalDateTime since,
                                            @Param("after") CashPaymentCandidate after, @Param("limit") int limit);

    List<LedgerTransaction> transactions(@Param("orders") List<String> orders, @Param("lock") boolean lock);

    List<LedgerHistoryLine> receipts(@Param("number") String number);

    List<LedgerHistoryLine> payments(@Param("number") String number);

    List<String> orderNumbers(@Param("numbers") List<String> numbers);

    List<LedgerPart> lockParts(@Param("numbers") List<String> numbers);

    int settleParts(@Param("numbers") List<String> numbers, @Param("actor") Long actor);

    boolean existingTransaction(@Param("serials") List<String> serials);

    int receive(@Param("post") LedgerPosting post);

    int pay(@Param("post") LedgerPosting post);

    int bumpVersion(@Param("balance") LedgerBalance balance, @Param("actor") long actor);

    int receiptImages(@Param("images") List<LedgerImage> images);

    int paymentImages(@Param("images") List<LedgerImage> images);
}
