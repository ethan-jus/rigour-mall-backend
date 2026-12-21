package com.rigour.mall.usecase.aftersale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform.Access;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.trade.api.TradeOrderAdministration;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Check;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.DeliveryMode;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Quality;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Ship;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

class AfterSaleAccessTest {
    @Test
    void warehouseReaderCannotProbeOrdersWithOrWithoutWarehouseOnItemWrites() {
        var reader = new Access(1, "reader", "仓库查看", 1, false, List.of(), Set.of(2L), Set.of(2L),
                Map.of("warehouseDetail", Scope.UNIT, "warehouseDetail.afterSale", Scope.UNIT));
        var actor = new Actor(reader, "127.0.0.1");
        var orders = mock(TradeOrderAdministration.class);
        var queries = new AfterSaleQueries(null, null, null, null, null, null, null);
        var commands = new AfterSaleCommands(queries, null, orders, null, null, null, null, null, null,
                null, mock(PlatformTransactionManager.class));
        var check = new Check(1, 1, 1, Quality.QUALIFIED, null, List.of());
        var ship = new Ship(1, 1, DeliveryMode.SELF, null, null, null, List.of(1L));
        for (var access : List.of(AfterSaleAccess.admin(actor, null), AfterSaleAccess.admin(actor, 3L))) {
            assertThatThrownBy(() -> commands.check(access, "QA-ORDER", "QA-AF", "check", check))
                    .isInstanceOfSatisfying(BizException.class, error -> assertThat(error.httpStatus()).isEqualTo(403));
            assertThatThrownBy(() -> commands.ship(access, "QA-ORDER", "QA-AF", "ship", ship))
                    .isInstanceOfSatisfying(BizException.class, error -> assertThat(error.httpStatus()).isEqualTo(403));
        }
        verifyNoInteractions(orders);
    }
}
