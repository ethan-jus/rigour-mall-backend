package com.rigour.mall.customer.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.customer.api.ClubDirectory.ClubItem;
import com.rigour.mall.customer.api.ClubDirectory.ClubSaveCommand;
import com.rigour.mall.customer.api.ClubDirectory.LevelRuleInput;
import com.rigour.mall.customer.api.ClubDirectory.ManagerInput;
import com.rigour.mall.customer.api.ClubInvoiceReads;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.web.admin.customer.AdminClubController.SaveClubRequest;
import jakarta.validation.Validation;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class ClubProfileTest {
    @Test
    void createAndUpdateRequireOwnerAndFullAddressAndManagerButAllowDefaultTierAndNoAttachments() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var missing = new SaveClubRequest(null, null, null, "测试门店", null, null,
                    null, "", " ", "　", " ", null, null, null, null, null, null);
            assertThat(validator.validate(missing)).extracting(error -> error.getPropertyPath().toString())
                    .containsExactlyInAnyOrder("ownerName", "ownerPhone", "provinceCode", "cityCode",
                            "districtCode", "detailAddress", "managers");

            var valid = new SaveClubRequest(1L, null, null, "测试门店", null, null,
                    "410000", "410300", "410311", "测试路 1 号", "负责人", "13900000000",
                    null, null, null, List.of(new ManagerInput("店长", "13900000001")), null);
            assertThat(validator.validate(valid)).isEmpty();
        }
    }

    private final ClubMapper mapper = mock(ClubMapper.class);
    private final DatabaseClubDirectory clubs = new DatabaseClubDirectory(mapper, new IdGenerator(1), mock(ClubInvoiceReads.class));
    private final ClubSaveCommand draft = new ClubSaveCommand("TEST1", null, "测试门店", null, null,
            "410000", "410300", "410311", "测试路 1 号", "负责人", "13900000000",
            null, null, null, null, null);

    @Test
    void invalidRegionStopsBothWritesBeforeChangingTheProfileOrRoles() {
        when(mapper.selectById(1L)).thenReturn(mock(ClubItem.class));
        assertThatThrownBy(() -> clubs.create(draft, 8L)).isInstanceOf(BizException.class).hasMessageContaining("区县");
        assertThatThrownBy(() -> clubs.update(1L, 1L, draft, 8L)).isInstanceOf(BizException.class).hasMessageContaining("区县");
        verify(mapper).selectById(1L);
        verify(mapper, times(2)).validRegion("410000", "410300", "410311");
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void ownerAloneCannotCreateOrEdit() {
        when(mapper.validRegion("410000", "410300", "410311")).thenReturn(true);
        when(mapper.selectById(anyLong())).thenReturn(mock(ClubItem.class));
        assertThatThrownBy(() -> clubs.create(draft, 8L)).hasMessageContaining("至少");
        assertThatThrownBy(() -> clubs.update(1L, 1L, draft, 8L)).hasMessageContaining("至少");
        verify(mapper, never()).activeRoles(anyLong());
    }

    @Test
    void minimalProfileDefaultsToNormalWithOwnerAndManager() {
        when(mapper.validRegion("410000", "410300", "410311")).thenReturn(true);
        when(mapper.selectById(anyLong())).thenReturn(mock(ClubItem.class));
        var saved = clubs.create(new ClubSaveCommand("TEST1", null, "测试门店", null, null,
                "410000", "410300", "410311", "测试路 1 号", "负责人", "13900000000",
                null, null, null, List.of(new ManagerInput("店长", "13900000001")), null), 8L);
        verify(mapper).insertRole(anyLong(), anyLong(), eq("MANAGER"), eq("店长"), eq("13900000001"), eq(8L));
        assertThat(saved.attachments()).isEmpty();
        verify(mapper).insertClub(anyLong(), eq("TEST1"), isNull(), eq("测试门店"), eq("ENABLED"), eq("NORMAL"),
                eq("410000"), eq("410300"), eq("410311"), eq("测试路 1 号"), isNull(), isNull(), isNull(), eq(8L));
        verify(mapper).insertRole(anyLong(), anyLong(), eq("OWNER"), eq("负责人"), eq("13900000000"), eq(8L));
    }

    @Test
    void rejectsInvalidOwnerPhoneAndDuplicateManagerBeforeRoleWrites() {
        when(mapper.validRegion("410000", "410300", "410311")).thenReturn(true);
        for (String phone : List.of("123", "13900000000")) {
            var invalid = new ClubSaveCommand("TEST1", null, "测试门店", null, null,
                    "410000", "410300", "410311", "测试路 1 号", "负责人", phone, null, null, null,
                    List.of(new ManagerInput("店长", "13900000000")), null);
            assertThatThrownBy(() -> clubs.create(invalid, 8L)).isInstanceOf(BizException.class)
                    .hasMessageContaining(phone.length() == 11 ? "重复" : "格式");
        }
        verify(mapper, never()).activeRoles(anyLong());
    }

    @Test
    void additionalLevelKeepsFractionalDiscountAndRejectsDuplicateCodes() {
        var rule = new LevelRuleInput("D", "D 级", new BigDecimal("20000"), new BigDecimal("0.65"));
        clubs.saveLevelRules(List.of(rule), 8L);
        verify(mapper).insertLevelRule(anyLong(), org.mockito.ArgumentMatchers.anyString(), eq("D"), eq("D 级"),
                eq(new BigDecimal("20000")), eq(new BigDecimal("0.65")), eq(8L));
        assertThatThrownBy(() -> clubs.saveLevelRules(List.of(rule, rule), 8L)).hasMessageContaining("重复");
    }
}
