package com.rigour.mall.web.admin.trade;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rigour.mall.identity.api.StaffPlatform.Access;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.usecase.payment.RefundRetryCommands;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AdminOrderRefundControllerTest {
    @Test
    void retryDelegatesWithActorPathValuesAndIdempotencyKey() throws Exception {
        var commands = mock(RefundRetryCommands.class);
        var actor = new Actor(new Access(7L, "staff", "员工", 1, false, List.of(), Set.of(), Set.of(),
                Map.of("orders", Scope.ALL, "orders.refundRetry", Scope.ALL)), "127.0.0.1");
        when(commands.retry(actor, "DD1", "TK1", "key-1"))
                .thenReturn(new RefundRetryCommands.RetryResult("TK1", 2, "PENDING"));
        var mvc = MockMvcBuilders.standaloneSetup(new AdminOrderRefundController(commands)).build();

        mvc.perform(post("/api/admin/v1/orders/DD1/refunds/TK1/retries")
                        .requestAttr("actor", actor)
                        .header("Idempotency-Key", "key-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refundNo").value("TK1"))
                .andExpect(jsonPath("$.attemptNo").value(2))
                .andExpect(jsonPath("$.status").value("PENDING"));

        verify(commands).retry(actor, "DD1", "TK1", "key-1");
    }
}
