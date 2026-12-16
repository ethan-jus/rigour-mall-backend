package com.rigour.mall.operations.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.operations.api.Banners;
import com.rigour.mall.operations.internal.BannerMapper.Position;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class BannerService implements Banners {
    private final BannerMapper mapper;

    BannerService(BannerMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Banner get(long id) {
        Banner banner = mapper.get(id);
        if (banner == null) {
            throw BizException.notFound("Banner 不存在");
        }
        return banner;
    }

    @Override
    public List<Banner> list(long offset, int limit) {
        return mapper.list(offset, limit);
    }

    @Override
    public Counts counts() {
        return mapper.counts();
    }

    @Override
    public List<Banner> candidates(LocalDateTime now) {
        return mapper.candidates(now);
    }

    @Override
    public Setting setting() {
        var value = mapper.setting(false);
        return value == null ? new Setting(5, 0) : new Setting(value.intervalSeconds() == 3 ? 3 : 5, value.version());
    }

    @Override
    public void interval(long staffId, long version, int seconds) {
        if (seconds != 3 && seconds != 5) {
            throw BizException.badRequest("轮播时间只能为 3 秒或 5 秒");
        }
        changed(mapper.interval(staffId, version, seconds));
    }

    @Override
    public void checkCreate(long staffId, String key) {
        if (mapper.created(staffId, key)) {
            throw BizException.duplicate("该请求已成功新增，请刷新列表");
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void create(long staffId, long id, String key, Draft draft, Image image) {
        lockOrder();
        Integer last = mapper.lastOrder();
        int order = last == null ? 1 : last == Integer.MAX_VALUE ? normalize(staffId) + 1 : last + 1;
        changed(mapper.insert(staffId, id, key, draft, image, order));
    }

    @Override
    public void edit(long staffId, long id, long version, Draft draft, Image image) {
        changed(mapper.edit(staffId, id, version, draft, image));
    }

    @Override
    public void visibility(long staffId, Banner banner, boolean enabled) {
        if (banner.enabled() == enabled) {
            throw BizException.stateConflict("上架状态未发生变化，请刷新");
        }
        changed(mapper.visibility(staffId, banner, enabled));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Banner move(long staffId, long id, long version, Direction direction, long neighborId, long neighborVersion) {
        lockOrder();
        var rows = mapper.positions();
        int index = -1;
        var seen = new HashSet<Integer>();
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            seen.add(row.sortOrder());
            if (row.id() == id) {
                index = i;
            }
        }
        int other = index + (direction == Direction.UP ? -1 : 1);
        if (index < 0 || other < 0 || other >= rows.size() || rows.get(other).id() != neighborId) {
            throw BizException.stateConflict("相邻位置已改变，请刷新后重试");
        }
        if (rows.get(index).version() != version || rows.get(other).version() != neighborVersion) {
            throw BizException.versionConflict("相邻 Banner 已更新，请刷新后重试");
        }
        // 旧数据可能同序。直接把交换后的最终位置写入，避免两次更新导致版本多加一次。
        boolean ties = seen.size() != rows.size();
        for (int i = 0; i < rows.size(); i++) {
            int target = i == index ? other : i == other ? index : i;
            int order = ties ? target + 1 : rows.get(target).sortOrder();
            if (target != i || rows.get(i).sortOrder() != order) {
                changed(mapper.move(staffId, rows.get(i), order));
            }
        }
        return get(id);
    }

    private int normalize(long staffId) {
        List<Position> rows = mapper.positions();
        int order = 0;
        for (var row : rows) {
            changed(mapper.move(staffId, row, ++order));
        }
        return order;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Banner delete(long staffId, long id, long version) {
        lockOrder();
        var banner = get(id);
        banner.requireEditable(version);
        changed(mapper.delete(staffId, id, version));
        return banner;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean referenced(long bannerId, long fileId, String key) {
        // 提交结果不明时须先等待本单在途写入结束，再建立读快照。返回后才允许发起外部删除。
        mapper.lockReference(bannerId);
        return mapper.referenced(fileId, key);
    }

    // 顺序变动共用唯一设置行，必须持锁到业务和审计一起提交，不能提升设置版本。
    private void lockOrder() {
        if (mapper.setting(true) == null) {
            throw BizException.stateConflict("首页设置缺失，请先核对迁移");
        }
    }

    private static void changed(int rows) {
        if (rows != 1) {
            throw BizException.versionConflict("配置已改变，请刷新后重试");
        }
    }
}
