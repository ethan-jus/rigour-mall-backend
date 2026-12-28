package com.rigour.mall.usecase.operations;

import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.operations.api.Announcements;
import com.rigour.mall.operations.api.Announcements.Draft;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ManageAnnouncements {
    private final Announcements announcements;
    private final AnnouncementReads reads;
    private final StaffPlatform staff;
    private final IdGenerator ids;
    private final HomeCache cache;

    public ManageAnnouncements(Announcements announcements, AnnouncementReads reads, StaffPlatform staff,
                               IdGenerator ids, HomeCache cache) {
        this.announcements = announcements;
        this.reads = reads;
        this.staff = staff;
        this.ids = ids;
        this.cache = cache;
    }

    @Transactional
    public String create(Actor actor, String key, Draft draft) {
        long staffId = actor.access().id();
        announcements.checkCreate(staffId, key);
        reads.validate(draft);
        long id = ids.nextId();
        announcements.create(staffId, id, key, draft);
        auditAndInvalidate(actor, "新增", id, draft.title());
        return Long.toString(id);
    }

    @Transactional
    public void edit(Actor actor, long id, long version, Draft draft) {
        var current = announcements.get(id);
        current.checkVersion(version);
        reads.validate(draft);
        announcements.edit(actor.access().id(), id, version, draft);
        auditAndInvalidate(actor, "编辑", id, draft.title());
    }

    @Transactional
    public void visibility(Actor actor, long id, long version, boolean enabled) {
        var row = announcements.get(id);
        row.checkVersion(version);
        if (enabled) {
            reads.validate(new Draft(row.title(), row.content(), row.startAt(), row.endAt()));
        }
        announcements.visibility(actor.access().id(), row, enabled);
        auditAndInvalidate(actor, enabled ? "发布" : "下线", id, row.title());
    }

    @Transactional
    public void delete(Actor actor, long id, long version) {
        var old = announcements.delete(actor.access().id(), id, version);
        auditAndInvalidate(actor, "删除", id, old.title());
    }

    private void auditAndInvalidate(Actor actor, String action, long id, String title) {
        cache.invalidateAfterCommit(HomeCache.NOTICES);
        staff.record(actor, "首页公告", action, id + " · " + title, true);
    }
}
