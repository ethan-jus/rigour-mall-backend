package com.rigour.mall.operations.internal;

import com.rigour.mall.operations.api.HomeHot.Counts;
import com.rigour.mall.operations.api.HomeHot.Draft;
import com.rigour.mall.operations.api.HomeHot.Manual;
import com.rigour.mall.operations.api.HomeHot.Mode;
import com.rigour.mall.operations.api.HomeHot.Setting;
import com.rigour.mall.operations.api.HomeHot.Threshold;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;

@Mapper
interface HomeHotMapper {
    Setting setting(boolean lock);
    Long lockSetting();
    int mode(long staffId, long version, Mode mode);
    List<Threshold> thresholds();
    Threshold threshold(String saleProductNo);
    int insertThreshold(long staffId, long id, String saleProductNo, int threshold);
    int updateThreshold(long staffId, long id, long version, int threshold);
    Manual getManual(long id);
    List<Manual> manuals(long offset, int limit);
    Counts manualCounts();
    List<Manual> manualCandidates(LocalDateTime now);
    List<Manual> overlappingManual(long excludeId, LocalDateTime startAt, LocalDateTime endAt);
    boolean created(long staffId, String key);
    int insertManual(long staffId, long id, String key, Draft draft);
    int editManual(long staffId, long id, long version, Draft draft);
    int enableManual(long staffId, Manual manual);
    int disableManual(long staffId, Manual manual);
    int deleteManual(long staffId, long id, long version);
}
