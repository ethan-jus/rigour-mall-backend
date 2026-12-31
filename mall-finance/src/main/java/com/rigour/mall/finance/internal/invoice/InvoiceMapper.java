package com.rigour.mall.finance.internal.invoice;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rigour.mall.finance.api.invoice.InvoiceAllocation;
import com.rigour.mall.finance.api.invoice.InvoiceAttachment;
import com.rigour.mall.finance.api.invoice.InvoiceGroup;
import com.rigour.mall.finance.api.invoice.InvoiceProfile;
import com.rigour.mall.finance.api.invoice.InvoiceQuery;
import com.rigour.mall.finance.api.invoice.InvoiceRow;
import com.rigour.mall.finance.api.invoice.InvoiceReversals;
import com.rigour.mall.finance.api.invoice.InvoiceSource;
import com.rigour.mall.finance.api.invoice.InvoiceReservation;
import com.rigour.mall.finance.api.invoice.PendingSupplierGroup;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 进销项按业务号读取，状态更新同时校验原版本。 */
@Mapper
interface InvoiceMapper extends BaseMapper<InvoiceRequestRow> {
    List<InvoiceReversals.History> history(@Param("keyword") String keyword, @Param("red") String red,
                                          @Param("offset") long offset, @Param("limit") int limit);
    InvoiceReversals.Receipt receipt(@Param("red") String red);
    int registerFile(@Param("red") String red, @Param("reason") String reason, @Param("digest") String digest);
    List<String> reversedOrders(@Param("orders") List<String> orderNos);
    List<String> reversedNumbers(@Param("numbers") List<String> numbers);
    boolean hasRed(@Param("no") String invoiceNo);
    InvoiceReversals.Source reopenSource(@Param("red") String red);
    int linkReopen(@Param("red") String red, @Param("no") String no, @Param("actor") long actor);
    InvoiceReversals.Linked lockLinked(@Param("no") String no);
    int restoreRequest(@Param("item") InvoiceAllocation item, @Param("old") InvoiceReversals.Linked old,
                       @Param("actor") long actor);
    int restoreAllocation(@Param("item") InvoiceAllocation item, @Param("old") InvoiceReversals.Linked old,
                          @Param("actor") long actor);
    String recordedReversal(@Param("r") InvoiceReversals.Receipt receipt);
    int reserveReversal(@Param("r") InvoiceReversals.Receipt receipt, @Param("red") String red,
                        @Param("id") long id, @Param("actor") long actor);
    int redDocument(@Param("r") InvoiceReversals.Receipt receipt, @Param("red") String red,
                    @Param("id") long id, @Param("actor") long actor);

    List<InvoiceRow> rows(@Param("q") InvoiceQuery q, @Param("no") String no,
                          @Param("offset") long offset, @Param("size") int size);
    InvoiceRow pendingSupplier(@Param("payableNo") String payableNo);
    List<PendingSupplierGroup> pendingSupplierGroups();
    List<InvoiceGroup> groups(@Param("q") InvoiceQuery q);
    List<InvoiceAllocation> allocations(@Param("requests") List<String> requests);
    List<InvoiceAllocation> documentOrders(@Param("invoiceNo") String invoiceNo);
    List<InvoiceAttachment> files(@Param("no") String no);
    List<InvoiceReservation> reserved(@Param("orderNos") List<String> orderNos, @Param("excluding") String excluding);
    Long lock(@Param("no") String no);
    int allocate(@Param("items") List<AllocationRow> items,
                 @Param("actor") long actor, @Param("invoice") String invoice);
    int updateRequest(@Param("row") InvoiceRow row, @Param("profile") InvoiceProfile profile,
                      @Param("actor") long actor, @Param("state") String state);
    int touchPayable(@Param("no") String no, @Param("version") long version, @Param("actor") long actor);
    int supplier(@Param("no") String no, @Param("id") long id, @Param("p") InvoiceProfile profile,
                 @Param("s") InvoiceSource source, @Param("actor") long actor);
    int documentDate(@Param("s") InvoiceSource source, @Param("actor") long actor);
    int supplierFile(@Param("no") String no, @Param("s") InvoiceSource source, @Param("actor") long actor);
    int retire(@Param("no") String no, @Param("actor") long actor);
    boolean existsNumber(@Param("no") String no);
}
