package com.rigour.mall.operations.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.operations.api.HomeHot;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class HomeHotService implements HomeHot {
    private final HomeHotMapper mapper;

    HomeHotService(HomeHotMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Setting setting() {
        Setting setting = mapper.setting(false);
        if (setting == null) {
            throw BizException.stateConflict("首页设置缺失，请先核对迁移");
        }
        return setting;
    }

    @Override
    public void mode(long staffId, long version, Mode mode) {
        if (mode == null) {
            throw BizException.badRequest("请选择热销推荐模式");
        }
        var current = setting();
        if (current.version() != version) {
            throw BizException.versionConflict("首页设置已更新，请刷新后重试");
        }
        if (current.mode() == mode) {
            return;
        }
        changed(mapper.mode(staffId, version, mode));
    }

    @Override
    public void lockSettings() {
        if (mapper.lockSetting() == null) {
            throw BizException.stateConflict("首页设置缺失，请先核对迁移");
        }
    }

    @Override
    public List<Threshold> thresholds() {
        return mapper.thresholds();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Threshold saveThreshold(long staffId, long newId, String saleProductNo, Long expectedVersion, int threshold) {
        if (threshold < 0 || threshold > 1_000_000_000) {
            throw BizException.badRequest("阈值须为 0 至 1000000000 的整数");
        }
        var existing = mapper.threshold(saleProductNo);
        if (existing == null) {
            if (expectedVersion != null && expectedVersion != 0) {
                throw BizException.versionConflict("阈值已被修改，请刷新后重试");
            }
            try {
                changed(mapper.insertThreshold(staffId, newId, saleProductNo, threshold));
            } catch (DuplicateKeyException duplicate) {
                throw BizException.versionConflict("阈值已被修改，请刷新后重试");
            }
            return mapper.threshold(saleProductNo);
        }
        if (expectedVersion == null || expectedVersion != existing.version()) {
            throw BizException.versionConflict("阈值已被修改，请刷新后重试");
        }
        changed(mapper.updateThreshold(staffId, existing.id(), expectedVersion, threshold));
        return mapper.threshold(saleProductNo);
    }

    @Override
    public Manual getManual(long id) {
        Manual manual = mapper.getManual(id);
        if (manual == null) {
            throw BizException.notFound("热销配置不存在");
        }
        return manual;
    }

    @Override
    public List<Manual> manuals(long offset, int limit) {
        return mapper.manuals(offset, limit);
    }

    @Override
    public Counts manualCounts() {
        return mapper.manualCounts();
    }

    @Override
    public List<Manual> manualCandidates(LocalDateTime now) {
        return mapper.manualCandidates(now);
    }

    @Override
    public List<Manual> overlappingManual(long excludeId, LocalDateTime startAt, LocalDateTime endAt) {
        return mapper.overlappingManual(excludeId, startAt, endAt);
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
        try {
            changed(mapper.insertManual(staffId, id, key, draft));
        } catch (DuplicateKeyException duplicate) {
            throw BizException.duplicate("该请求已成功新增，请刷新列表");
        }
    }

    @Override
    public void edit(long staffId, long id, long version, Draft draft) {
        getManual(id).requireEditable(version);
        changed(mapper.editManual(staffId, id, version, draft));
    }

    @Override
    public void visibility(long staffId, Manual manual, boolean enabled) {
        if (manual.enabled() == enabled) {
            throw BizException.stateConflict("生效状态未发生变化，请刷新");
        }
        changed(enabled ? mapper.enableManual(staffId, manual) : mapper.disableManual(staffId, manual));
    }

    @Override
    public Manual delete(long staffId, long id, long version) {
        var manual = getManual(id);
        manual.requireEditable(version);
        changed(mapper.deleteManual(staffId, id, version));
        return manual;
    }

    private static void changed(int rows) {
        if (rows != 1) {
            throw BizException.versionConflict("配置已改变，请刷新后重试");
        }
    }
}
