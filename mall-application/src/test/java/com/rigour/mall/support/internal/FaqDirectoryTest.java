package com.rigour.mall.support.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.support.api.FaqDirectory.Draft;
import java.util.List;
import org.junit.jupiter.api.Test;

class FaqDirectoryTest {
    private final FaqMapper mapper = mock(FaqMapper.class);
    private final DatabaseFaqDirectory directory = new DatabaseFaqDirectory(mapper, new IdGenerator(1));
    private static final Draft QUICK = new Draft(" 发货时间 ", " 查看订单 ", "物流与发货", true, true);

    @Test
    void fullLimitAppliesToCreationEditingAndReactivationButAllowsDisabledShortcuts() {
        when(mapper.lockShortcutLimit()).thenReturn(4);
        when(mapper.activeShortcutIds()).thenReturn(List.of(1L, 2L, 3L));
        when(mapper.lockQuestion(4)).thenReturn(new FaqRow(4L, "QUICK", "其他问题", "问", "答", 9, false, false, 1));
        assertThatThrownBy(() -> directory.create(QUICK, 71)).isInstanceOf(BizException.class).hasMessageContaining("最多设置3条");
        assertThatThrownBy(() -> directory.edit(4, 1, QUICK, true, 71)).hasMessageContaining("最多设置3条");
        assertThatThrownBy(() -> directory.setEnabled(4, 1, true, 71)).hasMessageContaining("最多设置3条");
        verify(mapper, never()).updateQuestion(any(), anyLong());
        var disabled = directory.create(new Draft("发货时间", "查看订单", "物流与发货", false, true), 71);
        assertThat(disabled.enabled()).isFalse();
        assertThat(disabled.shortcut()).isTrue();
        verify(mapper).insertQuestion(any(FaqRow.class), eq(71L));
    }

    @Test
    void editingExcludesSelfPreservesOrderAndAdvancesVersion() {
        when(mapper.lockShortcutLimit()).thenReturn(3);
        when(mapper.activeShortcutIds()).thenReturn(List.of(1L, 2L, 3L));
        when(mapper.lockQuestion(1)).thenReturn(new FaqRow(1L, "QUICK", "其他问题", "问", "答", 9, true, false, 7));
        when(mapper.updateQuestion(any(), anyLong())).thenReturn(1);
        var edited = directory.edit(1, 7, QUICK, false, 71);
        assertThat(edited.version()).isEqualTo(8);
        verify(mapper).updateQuestion(new FaqRow(1L, "QUICK", "物流与发货", "发货时间", "查看订单", 9, true, false, 7), 71);
    }

    @Test
    void cannotBypassVisibilityPermissionOrOverwriteStaleRows() {
        when(mapper.lockShortcutLimit()).thenReturn(3);
        when(mapper.lockQuestion(2)).thenReturn(new FaqRow(2L, "NORMAL", "其他问题", "问", "答", 1, false, false, 2));
        assertThatThrownBy(() -> directory.edit(2, 2, QUICK, false, 71)).isInstanceOf(BizException.class)
                .extracting(ex -> ((BizException) ex).httpStatus()).isEqualTo(403);
        assertThatThrownBy(() -> directory.edit(2, 1, QUICK, true, 71)).hasMessageContaining("已更新或移除");
        assertThatThrownBy(() -> directory.setEnabled(2, 1, true, 71)).hasMessageContaining("已更新或移除");
        verify(mapper, never()).updateQuestion(any(), anyLong());
        when(mapper.deleteQuestion(2, 2, 71)).thenReturn(1, 0);
        directory.delete(2, 2, 71);
        assertThatThrownBy(() -> directory.delete(2, 2, 71)).hasMessageContaining("已更新或移除");
    }
}
