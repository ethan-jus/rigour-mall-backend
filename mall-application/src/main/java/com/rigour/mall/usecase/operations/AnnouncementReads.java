package com.rigour.mall.usecase.operations;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.operations.api.Announcements;
import com.rigour.mall.operations.api.Announcements.Draft;
import com.rigour.mall.operations.api.Announcements.Notice;
import com.rigour.mall.operations.api.Announcements.Phase;
import com.rigour.mall.operations.api.Announcements.Status;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AnnouncementReads {
    @Schema(name = "AnnouncementSummary")
    public record Summary(long total, long published, long visible, long pending, long offline) {}

    @Schema(name = "AnnouncementAdminRow", description = "管理端公告。正文仅在详情返回")
    public record AdminRow(String id, String title, String content, Instant startAt, Instant endAt,
                           Status status, Phase displayPhase, boolean visible, Instant firstPublishedAt,
                           long version, Instant updatedAt, String updatedBy) {}

    @Schema(name = "AnnouncementPage")
    public record Page(List<AdminRow> items, long total, int page, int size, Summary summary,
                       Instant serverTime, Instant nextChangeAt) {}

    @Schema(name = "AnnouncementCard")
    public record Card(String id, String title) {}

    @Schema(name = "AnnouncementHome")
    public record Home(Instant serverTime, Instant nextChangeAt, List<Card> items) {}

    @Schema(name = "AnnouncementArticle", description = "纯文本公告正文，支持 # 至 ### 标题和 - 或 * 项目列表")
    public record Article(String id, String title, String content, Instant startAt, Instant endAt) {}

    private final Announcements announcements;
    private final HomeCache cache;

    public AnnouncementReads(Announcements announcements, HomeCache cache) {
        this.announcements = announcements;
        this.cache = cache;
    }

    public Page page(int page, int size) {
        PageResponse.validate(page, size);
        LocalDateTime now = now();
        var counts = announcements.counts(now);
        var rows = announcements.list((page - 1L) * size, size);
        var items = rows.stream().map(row -> admin(row, false)).toList();
        var summary = new Summary(counts.total(), counts.published(), counts.visible(), counts.pending(),
                counts.offline());
        return new Page(items, counts.total(), page, size, summary, instant(now),
                boundary(announcements.candidates(now), now));
    }

    public AdminRow detail(long id) {
        return admin(announcements.get(id), true);
    }

    private static AdminRow admin(Notice row, boolean detail) {
        return new AdminRow(Long.toString(row.id()), row.title(), detail ? row.content() : null,
                instant(row.startAt()), instant(row.endAt()), row.status(), row.phase(now()),
                row.active(now()), instant(row.firstPublishedAt()), row.version(), instant(row.updatedAt()),
                row.updatedBy() == null ? null : row.updatedBy().toString());
    }

    public Home home() {
        LocalDateTime now = now();
        var rows = cache.notices(now, () -> announcements.candidates(now));
        var items = rows.stream().filter(row -> row.active(now))
                .map(row -> new Card(Long.toString(row.id()), row.title())).toList();
        return new Home(instant(now), boundary(rows, now), items);
    }

    public Article article(long id) {
        var row = announcements.get(id);
        var now = now();
        if (!row.active(now)) {
            throw BizException.notFound("公告已下线或暂不可用");
        }
        return new Article(Long.toString(id), row.title(), row.content(), instant(row.startAt()),
                instant(row.endAt()));
    }

    void validate(Draft draft) {
        String field = draft.invalidField();
        if (field != null) {
            throw new HomeFieldError(field, switch (field) {
                case "title" -> "标题须为 1 至 100 字";
                case "content" -> "正文须为 1 至 20000 字的安全文本，不允许 HTML 或图文链接";
                case "endAt" -> "截止时间必须晚于开始时间";
                default -> "开始或截止时间缺失或无效";
            });
        }
    }

    private static Instant boundary(List<Notice> rows, LocalDateTime now) {
        return rows.stream().map(row -> row.phase(now) == Phase.SCHEDULED ? row.startAt() : row.endAt())
                .min(LocalDateTime::compareTo).map(AnnouncementReads::instant).orElse(null);
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private static Instant instant(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }
}
