package com.rigour.mall.web.admin.identity;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rigour.mall.config.GlobalExceptionHandler;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.UserDirectory;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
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

class AdminUserDeleteTest {
    private static final String PATH = "/api/admin/v1/identity/users/126239212850159700";
    private final UserDirectory users = mock(UserDirectory.class);
    private final StaffPlatform staff = mock(StaffPlatform.class);
    private final StaffPlatform.Actor actor = new StaffPlatform.Actor(
            new StaffPlatform.Access(9, "test", "测试", 1, false, List.of(), Set.of(), Set.of(), Map.of()), "");
    private final MockMvc mvc;

    AdminUserDeleteTest() {
        var proxy = new ProxyFactory(new AdminUserController(users, staff, mock(SystemDictionaries.class)));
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
    void deleteNeedsBothPageAndButtonEvenForAnEditor() throws Exception {
        grant("users", "users.edit", "users.status");
        mvc.perform(delete(PATH + "?version=3").requestAttr("actor", actor)).andExpect(status().isForbidden());
        grant("users.delete");
        mvc.perform(delete(PATH + "?version=3").requestAttr("actor", actor)).andExpect(status().isForbidden());
        verifyNoInteractions(users);
    }

    @Test
    void deletesOnlyAfterVersionIsSuppliedAndAuditsTheTarget() throws Exception {
        grant("users", "users.delete");
        mvc.perform(delete(PATH).requestAttr("actor", actor)).andExpect(status().isBadRequest());
        verifyNoInteractions(users);
        var record = mock(UserDirectory.UserItem.class);
        when(record.userNo()).thenReturn("U02");
        when(record.displayName()).thenReturn("测试用户");
        when(users.delete(126239212850159700L, 3L, 9L)).thenReturn(record);
        mvc.perform(delete(PATH + "?version=3").requestAttr("actor", actor)).andExpect(status().isNoContent());
        verify(staff).record(actor, "用户列表", "删除用户", "U02 · 测试用户", true);
    }
}
