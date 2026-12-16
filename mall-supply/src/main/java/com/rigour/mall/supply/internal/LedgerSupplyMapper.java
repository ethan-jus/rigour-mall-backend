package com.rigour.mall.supply.internal;

import com.rigour.mall.supply.api.LedgerPurchase;
import com.rigour.mall.supply.api.LedgerSupplier;
import com.rigour.mall.supply.api.LedgerSupplyReads;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 采购验收与供应商档案仍由供应域读取。 */
@Mapper
interface LedgerSupplyMapper extends LedgerSupplyReads {
    @Override
    List<LedgerSupplier> suppliers(@Param("codes") List<String> codes);

    @Override
    List<LedgerPurchase> purchases(@Param("receiptNos") List<String> receiptNos);
}
