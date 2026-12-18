package com.rigour.mall.supply.internal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.supply.api.SupplierDirectory.CooperationStatus;
import com.rigour.mall.supply.api.SupplierDirectory.ImportTarget;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierItem;
import org.junit.jupiter.api.Test;

class SupplierProfileTest {
    private final SupplierMapper mapper = mock(SupplierMapper.class);
    private final DatabaseSupplierDirectory directory = new DatabaseSupplierDirectory(mapper, mock(IdGenerator.class));

    @Test
    void toggleNeverRewritesCooperation() {
        var existing = mock(SupplierItem.class);
        when(existing.cooperationStatus()).thenReturn(CooperationStatus.COOPERATING);
        when(mapper.selectById(12)).thenReturn(existing);
        when(mapper.updateStatusByVersion(12, 1, false, 9)).thenReturn(1);
        when(mapper.updateStatusByVersion(12, 2, true, 9)).thenReturn(1);
        directory.updateStatus(12, 1, false, 9);
        when(existing.cooperationStatus()).thenReturn(CooperationStatus.PENDING_REVIEW);
        directory.updateStatus(12, 2, true, 9);
        verify(mapper).updateStatusByVersion(12, 1, false, 9);
        verify(mapper).updateStatusByVersion(12, 2, true, 9);
        verify(mapper, never()).countValidOffers(12);
    }

    @Test
    void enablingCooperatingSupplierChecksEffectiveOffersEvenWhenListCountIsPositive() {
        var item = mock(SupplierItem.class);
        when(item.cooperationStatus()).thenReturn(CooperationStatus.COOPERATING);
        when(item.shortName()).thenReturn("甲");
        when(item.creditCode()).thenReturn("913100000000000001");
        when(item.offerCount()).thenReturn(2L);
        when(mapper.selectById(12)).thenReturn(item);
        assertThatThrownBy(() -> directory.updateStatus(12, 2, true, 9))
                .isInstanceOf(BizException.class).hasMessageContaining("有效报价");
        verify(mapper, never()).updateStatusByVersion(12, 2, true, 9);
    }

    @Test
    void importTouchesOnlyBasicFieldsAndChecksVersion() {
        var target = new ImportTarget(42, "913100000000000001", 3);
        when(mapper.updateImportedBasics(42, 3, target.creditCode(), "甲公司", "甲", null, 9)).thenReturn(1, 0);
        directory.updateImportedBasics(target, "甲公司 ", "甲", "", 9);
        assertThatThrownBy(() -> directory.updateImportedBasics(target, "甲公司", "甲", "", 9))
                .isInstanceOf(BizException.class).hasMessageContaining("重新导入");
        verify(mapper, times(2)).updateImportedBasics(42, 3, target.creditCode(), "甲公司", "甲", null, 9);
        verifyNoMoreInteractions(mapper);
    }
}
