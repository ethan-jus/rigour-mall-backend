package com.rigour.mall.finance.internal.invoice;

import com.rigour.mall.finance.api.InvoiceStatus;
import com.rigour.mall.finance.api.invoice.MiniInvoiceEvent;
import com.rigour.mall.finance.api.invoice.MiniInvoiceReads;
import com.rigour.mall.finance.api.invoice.MiniInvoiceRecord;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 小程序专用查询，始终限定申请人，不联查供应商进项。 */
@Mapper
interface MiniInvoiceMapper extends MiniInvoiceReads {
    @Override
    long count(@Param("userNo") String userNo, @Param("status") InvoiceStatus status);

    @Override
    List<MiniInvoiceRecord> rows(@Param("userNo") String userNo, @Param("status") InvoiceStatus status,
                                 @Param("requestNo") String requestNo, @Param("offset") long offset,
                                 @Param("size") int size);

    @Override
    List<MiniInvoiceRecord> scan(@Param("userNo") String userNo, @Param("status") InvoiceStatus status,
                                 @Param("before") LocalDateTime before, @Param("beforeId") long beforeId, @Param("size") int size);

    @Override
    List<MiniInvoiceEvent> history(@Param("userNo") String userNo, @Param("requestNo") String requestNo);
}
