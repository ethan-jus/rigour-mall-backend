package com.rigour.mall.supply.api;

import java.util.List;

/** 财务账款只读接口。不回传供应商银行账户及联系方式。 */
public interface LedgerSupplyReads {
    /** 以当前批次非空的供应商编码集合读取档案，包括已停用档案。 */
    List<LedgerSupplier> suppliers(List<String> codes);

    /** 按当前批次非空采购验收单号集合读取验收合格的商品，禁止由主档推测采购事实。 */
    List<LedgerPurchase> purchases(List<String> receiptNos);
}
