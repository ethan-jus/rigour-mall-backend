package com.rigour.mall.web.mini;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.support.api.SupportDesk;
import com.rigour.mall.support.api.SupportDesk.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class MiniSupportControllerTest {
    private final SupportDesk desk = mock(SupportDesk.class);
    private final MiniSupportController controller = new MiniSupportController(desk);
    private final MiniBuyerPrincipal buyer = new MiniBuyerPrincipal(17);

    @Test
    void derivesIdentityFromLoginForAllCustomerOperations() {
        var submission = new Submission("订单与支付", "咨询", "已付款", "TEST");
        controller.submit(buyer, "submit", submission);
        verify(desk).submit(17, submission, "submit");
        for (var action : CustomerAction.values()) {
            var input = new Change(3, "说明", null, true);
            controller.respond(buyer, 92, action, "retry", input);
            verify(desk).respond(17, 92, action, input, "retry");
        }
    }

    @Test
    void projectionContainsNeitherNotesNorTheStaffDirectory() {
        var row = new Ticket(92, "CS92", "咨询", "订单与支付", Status.OPEN, 17, "测试会员", "测试电话",
                null, "TEST", null, null, "公开", null, null, null, null, 1);
        var message = new Message(3, "CUSTOMER", "会员", "MESSAGE", "公开", null);
        var privateNote = new Message(7, "STAFF", "客服", "NOTE", "内部", null);
        when(desk.forCustomer(17, 92)).thenReturn(new Conversation(row, List.of(message, privateNote)));
        when(desk.mine(17, 1)).thenReturn(new Page(List.of(row), 1, 1, List.of(), List.of(new Agent(8, "员工", "角色"))));
        assertThat(controller.detail(buyer, 92).messages()).containsExactly(message);
        var result = controller.mine(buyer, 1);
        assertThat(result.rows()).containsExactly(controller.detail(buyer, 92).ticket());
        assertThat(result.toString()).doesNotContain("测试电话", "员工", "内部");
    }
}
