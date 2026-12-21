package com.rigour.mall.usecase.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.operations.api.Announcements.Draft;
import com.rigour.mall.operations.api.Announcements.Notice;
import com.rigour.mall.operations.api.Announcements.Phase;
import com.rigour.mall.operations.api.Announcements.Status;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class AnnouncementRulesTest {
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 1, 0, 0);
    private static final LocalDateTime END = START.plusHours(1);

    @Test
    void validatesTextCodePointsAndRequiredSchedule() {
        assertThat(new Draft("中".repeat(100), "🎱".repeat(20000), START, END).invalidField()).isNull();
        assertThat(new Draft("中".repeat(101), "正文", START, END).invalidField()).isEqualTo("title");
        assertThat(new Draft(" ", "正文", START, END).invalidField()).isEqualTo("title");
        for (String content : new String[] {"", "  ", "🎱".repeat(20001), "<script>x</script>",
                "<!--注释-->", "![图](https://example.org)", "[点此](url)"}) {
            assertThat(new Draft("公告", content, START, END).invalidField()).isEqualTo("content");
        }
        assertThat(new Draft("公告", "1 < 2", START, END).invalidField()).isNull();
        for (var start : new LocalDateTime[] {null, LocalDateTime.of(99, 1, 1, 0, 0)}) {
            assertThat(new Draft("公告", "正文", start, END).invalidField()).isEqualTo("startAt");
        }
        for (var end : new LocalDateTime[] {null, START, START.minusDays(1)}) {
            assertThat(new Draft("公告", "正文", START, end).invalidField()).isEqualTo("endAt");
        }
    }

    @Test
    void phasesFollowPublicationAndScheduleWithoutRewritingStatus() {
        var published = notice(Status.PUBLISHED);
        assertThat(published.phase(START.minusSeconds(1))).isEqualTo(Phase.SCHEDULED);
        assertThat(published.phase(START)).isEqualTo(Phase.ACTIVE);
        assertThat(published.phase(END.minusSeconds(1))).isEqualTo(Phase.ACTIVE);
        assertThat(published.phase(END)).isEqualTo(Phase.ENDED);
        assertThat(published.active(START)).isTrue();
        assertThat(published.active(END)).isFalse();
        assertThat(published.phase(START)).isNotEqualTo(Phase.PENDING);

        var draft = notice(Status.PENDING);
        assertThat(draft.phase(START)).isEqualTo(Phase.PENDING);
        assertThat(draft.active(START)).isFalse();
        var offline = notice(Status.OFFLINE);
        assertThat(offline.phase(START)).isEqualTo(Phase.OFFLINE);
        assertThat(offline.active(START)).isFalse();
    }

    @Test
    void legacyPublishedNoticeWithoutEndTimeIsEndedInsteadOfFailing() {
        var legacy = new Notice(2, "旧公告", "正文", START, null, true, Status.PUBLISHED, START, 1, START, 7L);
        assertThat(legacy.phase(START)).isEqualTo(Phase.ENDED);
        assertThat(legacy.active(START)).isFalse();
        var missingStart = new Notice(3, "旧公告", "正文", null, END, true, Status.PUBLISHED, null, 1, START, 7L);
        assertThat(missingStart.phase(START)).isEqualTo(Phase.ENDED);
    }

    @Test
    void publishedNoticeCannotBeDeletedAndVersionsMustMatch() {
        var published = notice(Status.PUBLISHED);
        assertThatThrownBy(() -> published.requireDeletable(1))
                .isInstanceOf(BizException.class)
                .extracting(ex -> ((BizException) ex).errorCode())
                .isEqualTo(ErrorCode.STATE_CONFLICT);
        assertThatThrownBy(() -> published.requireDeletable(2))
                .isInstanceOf(BizException.class)
                .extracting(ex -> ((BizException) ex).errorCode())
                .isEqualTo(ErrorCode.VERSION_CONFLICT);
        notice(Status.PENDING).requireDeletable(1);
        notice(Status.OFFLINE).requireDeletable(1);
        assertThatThrownBy(() -> published.checkVersion(2))
                .isInstanceOf(BizException.class)
                .extracting(ex -> ((BizException) ex).errorCode())
                .isEqualTo(ErrorCode.VERSION_CONFLICT);
    }

    private static Notice notice(Status status) {
        return new Notice(1, "公告", "正文", START, END, status == Status.PUBLISHED, status,
                status == Status.PENDING ? null : START, 1, START, 7L);
    }
}
