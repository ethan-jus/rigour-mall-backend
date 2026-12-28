package com.rigour.mall;

import com.rigour.mall.supply.api.Logistics;
import com.rigour.mall.supply.api.Logistics.Kind;
import com.rigour.mall.supply.api.Logistics.Parcel;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = {
        "mall.scheduling.enabled=false", "mall.kuaidi100.enabled=true",
        "mall.kuaidi100.key=mock", "mall.kuaidi100.customer=mock",
        "mall.kuaidi100.secret=isolated-test-only-not-a-credential",
        "mall.kuaidi100.callback=https://test.invalid/api/callback/v1/kuaidi100/tracking"
})
class LogisticsWorkflowTest extends AdminHttpTestSupport {
    @Autowired Logistics logistics;

    @Test
    void lateShipmentSharesSignedSummaryWithoutAcceptingGoods() {
        logistics.register(new Parcel(Kind.CUSTOMER, "PS001", 0), "ORDER:TEST", "顺丰", "SF000001", "0000");
        jdbc.update("""
                UPDATE supply_logistics_waybill SET subscription='CLOSED', latest_state='SIGNED',
                    signed_at=UTC_TIMESTAMP(), synced_at=UTC_TIMESTAMP(), next_at=NULL WHERE owner_key='ORDER:TEST'
                """);
        jdbc.update("""
                INSERT INTO supply_shipment(id, shipment_no, task_id, order_no, warehouse_id, shipped_at)
                VALUES(970001, 'PS002', 1, 'DDTEST', 1, UTC_TIMESTAMP())
                """);
        logistics.register(new Parcel(Kind.CUSTOMER, "PS002", 0), "ORDER:TEST", "顺丰", "SF000001", "0000");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM supply_shipment_tracking t JOIN supply_shipment s ON s.id=t.shipment_id
                WHERE s.shipment_no='PS002' AND s.status='SHIPPED' AND t.signed_at IS NOT NULL
                """, Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM supply_logistics_waybill WHERE owner_key='ORDER:TEST'",
                Integer.class)).isOne();
    }
}
