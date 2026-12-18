package com.rigour.mall.support.internal;

import static com.rigour.mall.support.api.SupportDesk.Status.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.support.api.SupportDesk.*;
import com.rigour.mall.support.internal.SupportMapper.*;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SupportDeskTest {
    private final SupportMapper db = mock(SupportMapper.class);
    private final DatabaseSupportDesk desk = new DatabaseSupportDesk(db, new IdGenerator(1));
    private final Settings settings = new Settings("小盖", true, "21:00", "09:00", "", "欢迎", "响应说明", 1);

    @BeforeEach
    void configure() {
        when(db.receipt(any())).thenAnswer(i -> i.getArgument(0));
        when(db.member(7L, null)).thenReturn(new Member("客户", null, null));
        when(db.settings()).thenReturn(settings);
        when(db.update(anyLong(), anyLong(), any(), any(), any(), anyBoolean(), any())).thenReturn(1);
    }

    @Test
    void submitChecksOrderOwnershipAndNeverAutoAccepts() {
        assertThatThrownBy(() -> desk.submit(7, new Submission("其他问题", "", "描述", "OTHER"), "a"))
                .isInstanceOf(BizException.class);
        var write = desk.submit(7, new Submission("其他问题", " ", " 描述 ", null), "b");
        verify(db).insertTicket(write.id(), 7, new Member("客户", null, null), "描述", "其他问题");
        verify(db).append(anyLong(), eq(write.id()), isNull(), eq(7L), eq("客户"), eq("MESSAGE"), eq("描述"));
        verify(db, never()).agents(any());
        verify(db, never()).update(anyLong(), anyLong(), any(), any(), any(), anyBoolean(), any());
    }

    @Test
    void staleAndUnacceptedRepliesNeverAppend() {
        when(db.lock(3, null)).thenReturn(new State(OPEN, null, 2, 1));
        assertThatThrownBy(() -> desk.handle(8, "客服", 3, StaffAction.accept, new Change(1, null, null, null), "a"))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> desk.handle(8, "客服", 3, StaffAction.reply, new Change(2, "回复", null, null), "b"))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> desk.handle(8, "客服", 3, StaffAction.assign, new Change(2, null, 99L, null), "c"))
                .isInstanceOf(BizException.class);
        verify(db, never()).append(anyLong(), anyLong(), any(), anyLong(), any(), any(), any());
    }

    @Test
    void internalNoteDoesNotResumeTicketOrInvalidateCustomerConfirmation() {
        when(db.lock(3, null)).thenReturn(new State(PENDING_CONFIRM, 8L, 6, 4));
        desk.handle(8, "客服", 3, StaffAction.note, new Change(6, "内部", null, null), "a");
        verify(db).append(anyLong(), eq(3L), eq(8L), eq(8L), eq("小盖 · 客服"), eq("NOTE"), eq("内部"));
        verify(db).update(3, 6, 8L, PENDING_CONFIRM, 8L, true, null);
        when(db.lock(3, 7L)).thenReturn(new State(PENDING_CONFIRM, 8L, 7, 4));
        desk.respond(7, 3, CustomerAction.confirm, new Change(4, null, null, true), "b");
        verify(db).update(3, 7, null, RESOLVED, 8L, false, null);
    }

    @Test
    void onlyCustomerCanCloseAndResumeRequiresAnEligibleAgent() {
        when(db.lock(3, null)).thenReturn(new State(IN_PROGRESS, 8L, 2, 2));
        desk.handle(8, "客服", 3, StaffAction.resolve, new Change(2, "结果", null, null), "result");
        verify(db).update(3, 2, 8L, PENDING_CONFIRM, 8L, false, "结果");
        when(db.lock(3, 7L)).thenReturn(new State(PENDING_CONFIRM, 8L, 3, 3));
        desk.respond(7, 3, CustomerAction.confirm, new Change(3, null, null, false), "negative");
        verify(db).update(3, 3, null, OPEN, null, false, null);
        when(db.lock(3, 7L)).thenReturn(new State(RESOLVED, 8L, 8, 7));
        when(db.agents(8L)).thenReturn(List.of(new Agent(8, "客服", "客服专员")));
        assertThatThrownBy(() -> desk.respond(7, 3, CustomerAction.reopen, new Change(7, " ", null, null), "bad"))
                .isInstanceOf(BizException.class);
        desk.respond(7, 3, CustomerAction.reopen, new Change(7, "继续处理", null, null), "resume");
        verify(db).update(3, 8, null, IN_PROGRESS, 8L, false, null);
    }

    @Test
    void settingsAllowOvernightButRejectEqualTimesAndConflicts() {
        var invalid = new Settings("小盖", true, "21:00", "21:00", "", "欢迎", "响应说明", 1);
        assertThatThrownBy(() -> desk.configure(8, invalid, "a")).isInstanceOf(BizException.class);
        when(db.configure(8, settings)).thenReturn(1, 0);
        assertThat(desk.configure(8, settings, "b").replayed()).isFalse();
        assertThatThrownBy(() -> desk.configure(8, settings, "c")).isInstanceOf(BizException.class)
                .hasMessageContaining("已更新");
    }

    @Test
    void retryReturnsOriginalIdAndRejectsChangedPayload() {
        var first = new java.util.concurrent.atomic.AtomicReference<Receipt>();
        when(db.receipt(any())).thenAnswer(i -> {
            first.compareAndSet(null, i.getArgument(0));
            return first.get();
        });
        var submission = new Submission("其他问题", "问题", "内容", null);
        var write = desk.submit(7, submission, "retry");
        assertThat(desk.submit(7, submission, "retry")).isEqualTo(new Write(write.id(), true));
        assertThatThrownBy(() -> desk.submit(7, new Submission("其他问题", "修改", "内容", null), "retry"))
                .isInstanceOf(BizException.class);
        verify(db).insertTicket(anyLong(), eq(7L), any(), anyString(), anyString());
    }
}
