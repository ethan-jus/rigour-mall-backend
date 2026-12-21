package com.rigour.mall.operations.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.operations.api.Announcements;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class AnnouncementService implements Announcements {
    private final AnnouncementMapper mapper;

    AnnouncementService(AnnouncementMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Notice get(long id) {
        Notice notice = mapper.get(id);
        if (notice == null) {
            throw BizException.notFound("公告不存在");
        }
        return notice;
    }

    @Override
    public List<Notice> list(long offset, int limit) {
        return mapper.list(offset, limit);
    }

    @Override
    public Counts counts(LocalDateTime now) {
        return mapper.counts(now);
    }

    @Override
    public List<Notice> candidates(LocalDateTime now) {
        return mapper.candidates(now);
    }

    @Override
    public void checkCreate(long staffId, String key) {
        if (mapper.created(staffId, key)) {
            throw BizException.duplicate("该请求已成功新增，请刷新列表");
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void create(long staffId, long id, String key, Draft draft) {
        changed(mapper.insert(staffId, id, key, draft));
    }

    @Override
    public void edit(long staffId, long id, long version, Draft draft) {
        changed(mapper.edit(staffId, id, version, draft));
    }

    @Override
    public void visibility(long staffId, Notice notice, boolean enabled) {
        if (notice.status() == Status.PUBLISHED) {
            if (enabled) {
                throw BizException.stateConflict("公告已发布，请勿重复操作");
            }
            changed(mapper.offline(staffId, notice));
        } else {
            if (!enabled) {
                throw BizException.stateConflict("公告未发布，无需下线");
            }
            changed(mapper.publish(staffId, notice));
        }
    }

    @Override
    public Notice delete(long staffId, long id, long version) {
        var notice = get(id);
        notice.requireDeletable(version);
        changed(mapper.delete(staffId, id, version));
        return notice;
    }

    private static void changed(int rows) {
        if (rows != 1) {
            throw BizException.versionConflict("配置已改变，请刷新后重试");
        }
    }
}
