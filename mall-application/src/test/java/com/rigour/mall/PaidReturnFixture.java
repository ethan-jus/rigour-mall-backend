package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import org.springframework.beans.factory.annotation.Autowired;

import com.rigour.mall.usecase.finance.ledger.CashPaymentSettlement;

/** 两个已签收的实购行，折后分别 80 元、160 元；所有支付事实仅存在于容器。 */
abstract class PaidReturnFixture extends AdminHttpTestSupport {
    @Autowired CashPaymentSettlement cash;
    static final String order = "DD45201";
    final Browser admin = new Browser();

    long paidOrder() throws Exception {
        return paidOrder(false);
    }

    long paidOrder(boolean threeLines) throws Exception {
        admin.login("developer", BOOTSTRAP, 200);
        jdbc.update("""
                INSERT INTO identity_user (id,user_no,display_name)
                VALUES (45101,'BUYER45101','测试买家'),(45102,'OTHER45102','其他用户')
                """);
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,goods_amount,
                    discount_amount,payable_amount,status,created_at,paid_at,completed_at,current_price_version_no,freight_amount)
                VALUES (45201,'DD45201','PERSONAL','CASH','BUYER45101',300,60,240,'COMPLETED',
                    UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE,UTC_TIMESTAMP(6)-INTERVAL 10 SECOND,
                    UTC_TIMESTAMP(6)-INTERVAL 1 SECOND,1,0)
                """);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (45202,'DD45201',1,'SYSTEM_QUOTE',300,0.8,240)
                """);
        jdbc.update("""
                INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,sku_spec_snapshot,
                    ordered_qty,shipped_qty,accepted_qty,unit_price,sale_quantity,line_discount_amount,line_payable_amount)
                VALUES (45301,'DD45201','ZS41001','CHECK-A','CHECK-A','商品A','标准装',1,1,1,100,1,20,80),
                       (45302,'DD45201','ZS41002','CHECK-B','CHECK-B','商品B','标准装',1,1,1,200,1,40,160)
                """);
        if (threeLines) {
            // 同一成交总额下，A、B、C 每行折后 80 元。A 分两次签收，C 与 A 同商品不同规格。
            jdbc.update("""
                    UPDATE trade_order_item SET unit_price=IF(id=45301,50,100),ordered_qty=IF(id=45301,2,1),
                        shipped_qty=IF(id=45301,2,1),accepted_qty=IF(id=45301,2,1),sale_quantity=IF(id=45301,2,1),
                        line_discount_amount=20,line_payable_amount=80,base_unit_snapshot='盒'
                    WHERE order_no='DD45201'
                    """);
            jdbc.update("""
                    INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,sku_spec_snapshot,
                        ordered_qty,shipped_qty,accepted_qty,unit_price,sale_quantity,line_discount_amount,line_payable_amount,base_unit_snapshot)
                    VALUES (45303,'DD45201','ZS41003','CHECK-A','CHECK-C','商品C','加大装',1,1,1,100,1,20,80,'盒')
                    """);
        }
        jdbc.update("INSERT INTO finance_receivable(id,receivable_no,order_no,receivable_amount) VALUES (45501,'AR45501','DD45201',240)");
        jdbc.update("""
                INSERT INTO finance_payment_txn(id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                SELECT 45502,'ZF45502',order_no,'WECHAT','WX45502',240,'SUCCEEDED',paid_at,current_price_version_no
                FROM trade_order WHERE order_no='DD45201'
                """);
        assertThat(cash.settle(order, "WX45502")).isTrue();
        var warehouse = warehouse(admin, "退货验收仓").get("id").asLong();
        seed(45401, warehouse, 45301, 8101, "CHECK-A");
        seed(45402, warehouse, 45302, 8102, "CHECK-B");
        if (threeLines) {
            seed(45403, warehouse, 45303, 8103, "CHECK-C");
            seed(45404, warehouse, 45301, 8101, "CHECK-A");
        }
        return warehouse;
    }

    void seed(int id, long warehouse, int source, int sku, String code) {
        String no = "QA-SHIP-" + id;
        jdbc.update("""
                INSERT INTO supply_fulfillment_task (id,task_no,order_no,warehouse_id,status)
                VALUES (?,?,?,?,'SHIPPED')
                """, id, "QA-TASK-" + id, order, warehouse);
        jdbc.update("""
                INSERT INTO supply_fulfillment_line
                    (id,task_id,item_kind,source_line_id,sku_id,sku_code,product_name,quantity,shipped_qty)
                VALUES (?,?,'SALE',?,?,?,'退货商品',1,1)
                """, id, id, source, sku, code);
        jdbc.update("""
                INSERT INTO supply_shipment (id,shipment_no,task_id,order_no,warehouse_id,status,shipped_at)
                VALUES (?,?,?,?,?,'SHIPPED',UTC_TIMESTAMP())
                """, id, no, id, order, warehouse);
        jdbc.update("""
                INSERT INTO supply_shipment_item (id,shipment_id,order_item_id,order_gift_id,sku_id,is_gift,shipped_qty)
                VALUES (?,?,?,NULL,?,0,1)
                """, id, id, source, sku);
        jdbc.update("""
                INSERT INTO trade_delivery_acceptance
                    (id,order_no,shipment_no,acceptance_no,accept_mode,confirmer_id,accepted_at)
                VALUES (?,?,?,?,'BUYER_CONFIRM',?,UTC_TIMESTAMP())
                """, id, order, no, "QA-RECEIPT-" + id, 45101);
        jdbc.update("""
                INSERT INTO trade_delivery_acceptance_item (id,acceptance_id,order_item_id,item_kind,accepted_qty)
                VALUES (?,?,?,'SALE',1)
                """, id, id, source);
    }

}
