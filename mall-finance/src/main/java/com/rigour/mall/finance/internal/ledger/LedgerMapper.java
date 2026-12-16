package com.rigour.mall.finance.internal.ledger;

import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerHistoryLine;
import com.rigour.mall.finance.api.ledger.LedgerPosting;
import com.rigour.mall.finance.api.ledger.LedgerTransaction;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 账款读模型及带状态和版本条件的核销操作。 */
@Mapper
interface LedgerMapper {
    List<LedgerBalance> receivables(@Param("numbers") List<String> numbers, @Param("orderNo") String orderNo,
                                    @Param("before") Long before, @Param("limit") int limit, @Param("lock") boolean lock);

    List<LedgerBalance> payables(@Param("number") String number, @Param("before") Long before,
                                 @Param("limit") int limit, @Param("lock") boolean lock);

    List<LedgerBalance> confirmedOrders(@Param("orderNos") List<String> orderNos);

    boolean confirmed(@Param("number") String number);

    List<LedgerTransaction> transactions(@Param("orders") List<String> orders, @Param("lock") boolean lock);

    List<LedgerHistoryLine> receipts(@Param("number") String number);

    List<LedgerHistoryLine> payments(@Param("number") String number);

    List<String> orderNumbers(@Param("numbers") List<String> numbers);

    List<LedgerPart> lockParts(@Param("numbers") List<String> numbers);

    int settleParts(@Param("numbers") List<String> numbers, @Param("actor") long actor);

    boolean existingTransaction(@Param("serials") List<String> serials);

    int receive(@Param("post") LedgerPosting post);

    int pay(@Param("post") LedgerPosting post);

    int bumpVersion(@Param("balance") LedgerBalance balance, @Param("actor") long actor);

    int receiptImages(@Param("images") List<LedgerImage> images);

    int paymentImages(@Param("images") List<LedgerImage> images);
}
