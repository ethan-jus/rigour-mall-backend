package com.rigour.mall.web.admin;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rigour.mall.config.GlobalExceptionHandler;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.support.api.SupportDesk;
import com.rigour.mall.support.api.SupportDesk.*;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AdminSupportControllerTest {
    private static final String PATH = "/api/admin/v1/support/tickets/126239212850159700";
    private final SupportDesk desk = mock(SupportDesk.class);
    private final StaffPlatform staff = mock(StaffPlatform.class);
    private final StaffPlatform.Actor actor = new StaffPlatform.Actor(
            new StaffPlatform.Access(9, "test", "测试", 1, false, List.of(), Set.of(), Set.of(), Map.of()), "");
    private final MockMvc mvc;

    AdminSupportControllerTest() {
        var proxy = new ProxyFactory(new AdminSupportController(desk, staff));
        proxy.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        mvc = MockMvcBuilders.standaloneSetup(proxy.getProxy())
                .setControllerAdvice(new GlobalExceptionHandler(staff)).build();
    }

    private void grant(String... codes) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "test", null, AuthorityUtils.createAuthorityList(codes)));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void requiresPageAndTheExactButtonForEachAction() throws Exception {
        for (StaffAction action : StaffAction.values()) {
            var request = post(PATH + "/" + action).requestAttr("actor", actor)
                    .header("Idempotency-Key", "trial").contentType("application/json").content("{\"version\":2}");
            grant("customerService", "customerService.edit");
            mvc.perform(request).andExpect(status().isForbidden());
            grant("customerService." + action);
            mvc.perform(request).andExpect(status().isForbidden());
        }
        verifyNoInteractions(desk);
    }

    @Test
    void mapsLongIdsAndAuditsAssignment() throws Exception {
        grant("customerService", "customerService.assign");
        long target = 126239212850159700L;
        var change = new Change(2, null, target + 1, null);
        when(desk.handle(9, "测试", target, StaffAction.assign, change, "trial")).thenReturn(new Write(target, false));
        mvc.perform(post(PATH + "/assign").requestAttr("actor", actor)
                .header("Idempotency-Key", "trial").contentType("application/json")
                .content("{\"agentId\":\"126239212850159701\",\"version\":2}")).andExpect(status().isOk());
        verify(staff).record(actor, "客户服务", "分配工单", Long.toString(target), true);
    }
}
