package com.rigour.mall.operations.internal;

import com.rigour.mall.operations.api.Announcements.Counts;
import com.rigour.mall.operations.api.Announcements.Draft;
import com.rigour.mall.operations.api.Announcements.Notice;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;

@Mapper
interface AnnouncementMapper {
    Notice get(long id);
    List<Notice> list(long offset, int limit);
    Counts counts(LocalDateTime now);
    List<Notice> candidates(LocalDateTime now);
    boolean created(long staffId, String key);
    int insert(long staffId, long id, String key, Draft draft);
    int edit(long staffId, long id, long version, Draft draft);
    int publish(long staffId, Notice notice);
    int offline(long staffId, Notice notice);
    int delete(long staffId, long id, long version);
}
