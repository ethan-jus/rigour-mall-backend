package com.rigour.mall.usecase.operations;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;

/** 只操作应用层技术出箱，按事件类型隔离重试。 */
@Mapper
interface BannerCleanupMapper {
    record Job(long id, long bannerId, long fileId, String objectKey) {}

    int enqueue(Job job);
    List<Job> due();
    int claim(long id);
    int finish(long id);
}
