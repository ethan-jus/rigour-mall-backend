package com.rigour.mall.supply.internal;

import com.rigour.mall.supply.api.AfterSaleInventory;
import com.rigour.mall.supply.api.Inventory;
import com.rigour.mall.supply.api.Inventory.Balance;
import com.rigour.mall.supply.api.Inventory.Entry;
import com.rigour.mall.supply.api.Inventory.Inspection;
import com.rigour.mall.supply.api.Inventory.Line;
import com.rigour.mall.supply.api.Inventory.Lot;
import com.rigour.mall.supply.api.Inventory.Shipment;
import com.rigour.mall.supply.api.Inventory.TransferHeader;
import com.rigour.mall.supply.api.WarehouseDirectory.Option;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface InventoryMapper {
    record Movement(Long actor, long warehouse, long sku, String type, String no, long item,
                    int available, int transit, Long lot, String reason, int reserved, Long lineId) {
        Movement(long actor, long warehouse, long sku, String type, String no, long item,
                 int available, int transit, Long lot, String reason) {
            this(actor, warehouse, sku, type, no, item, available, transit, lot, reason, 0, null);
        }
    }
    record ReceiptRow(long orderId, long id, String no, Instant receivedAt, String photosJson) {}
    record TransferRow(long id, long warehouse, long version) {}
    record AfterSaleReceipt(String no, long item, long warehouse, long sku, int quantity, boolean valid) {
        boolean matches(AfterSaleInventory.Line line) {
            return valid && no.equals(line.afterSaleNo()) && item == line.itemId() && quantity == line.quantity()
                    && warehouse == line.delivery().warehouseId() && sku == line.delivery().skuId();
        }
    }
    record ExchangeEntry(String no, long id, long item, long warehouse, long sku, Long lot, String returnNo,
                         int reserved, boolean deduct, boolean valid) {}

    List<AfterSaleReceipt> afterSaleReceipts(List<AfterSaleInventory.Line> lines);
    Set<Long> exchangeableLots(long warehouse, long sku, String afterSaleNo);
    List<ExchangeEntry> exchangeEntries(List<String> numbers);
    Inventory.Source source(long warehouse, long lot);
    List<Inventory.Fulfillment> fulfillment(long warehouse);
    List<Balance> balances(long warehouse);
    List<Inventory.PurchaseTransit> purchaseTransit(long warehouse);
    List<Inventory.ChecklistRow> checklist(long warehouse, Long transferId);
    List<Lot> lots(long warehouse);
    List<Entry> ledger(long warehouse);
    List<Entry> ledgerBatch(long warehouse, Inventory.LedgerFilter filter, Entry cursor, int limit);
    Lot lockLot(long warehouse, long id);
    Integer available(long warehouse, long sku);
    List<Lot> availableLots(long warehouse, long sku);
    int changeLot(Long actor, long warehouse, long id, long version, int delta);
    int createLot(Movement m, String unit, int input, int pack);
    int operation(long id, long warehouse, long actor, String key);
    int ensureBalance(long id, Movement m);
    int changeBalance(@Param("m") Movement m);
    int append(long id, Movement m);

    List<TransferHeader> transfers(long warehouse);
    List<Line> lines(Long order, Long warehouse);
    List<ReceiptRow> receipts(long warehouse);
    List<Inspection> results(long warehouse);
    int dispatch(long id, long actor, String key, String no, Option source, Option target,
                 Shipment shipment, String photos);
    int dispatchItem(long id, long order, Lot lot, int qty);
    TransferRow lockOrder(long order);
    int sign(long id, long actor, String key, String no, TransferRow order, String photos);
    int signItem(long id, long receipt, Inspection i, String sku);
    int finish(long id, long version, String status, long actor);
}
