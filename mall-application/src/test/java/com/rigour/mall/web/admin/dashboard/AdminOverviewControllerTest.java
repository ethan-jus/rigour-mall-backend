package com.rigour.mall.web.admin.dashboard;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rigour.mall.config.GlobalExceptionHandler;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.usecase.dashboard.OverviewQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AdminOverviewControllerTest {
    private static final String PATH = "/api/admin/v1/overview";
    private static final String LINE = "/warehouses/114/pending/126239212850159700";
    private final OverviewQuery query = mock(OverviewQuery.class);
    private final StaffPlatform.Actor actor = mock(StaffPlatform.Actor.class);
    private final MockMvc mvc;

    AdminOverviewControllerTest() {
        var proxy = new ProxyFactory(new AdminOverviewController(query));
        proxy.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        mvc = MockMvcBuilders.standaloneSetup(proxy.getProxy())
                .setControllerAdvice(new GlobalExceptionHandler(mock(StaffPlatform.class))).build();
    }

    private void grant(String permission) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "test", null, AuthorityUtils.createAuthorityList(permission)));
    }

    @AfterEach
    void clear() { SecurityContextHolder.clearContext(); }

    @Test
    void requiresOverviewForSnapshotAndBothDrilldowns() throws Exception {
        grant("orders");
        for (var suffix : new String[]{"", LINE, LINE + "/check"}) {
            mvc.perform(get(PATH + suffix).requestAttr("actor", actor)).andExpect(status().isForbidden());
        }
        verifyNoInteractions(query);
    }

    @Test
    void checksUseTheFullLineIdAndAuthenticatedActor() throws Exception {
        grant("overview");
        mvc.perform(get(PATH + LINE + "/check").requestAttr("actor", actor)).andExpect(status().isOk());
        verify(query).check(actor, 114L, 126239212850159700L);
    }
}
