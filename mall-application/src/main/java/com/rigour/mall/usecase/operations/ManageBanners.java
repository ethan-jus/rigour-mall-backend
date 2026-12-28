package com.rigour.mall.usecase.operations;

import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.operations.api.Banners;
import com.rigour.mall.operations.api.Banners.Banner;
import com.rigour.mall.operations.api.Banners.Direction;
import com.rigour.mall.operations.api.Banners.Draft;
import com.rigour.mall.operations.api.Banners.Image;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ManageBanners {
    private final Banners banners;
    private final BannerReads reads;
    private final BannerImages images;
    private final BannerCleanup cleanup;
    private final StaffPlatform staff;
    private final IdGenerator ids;
    private final TransactionTemplate transaction;
    private final HomeCache cache;

    public ManageBanners(Banners banners, BannerReads reads, BannerImages images, BannerCleanup cleanup,
                         StaffPlatform staff, IdGenerator ids, TransactionTemplate transaction, HomeCache cache) {
        this.banners = banners;
        this.reads = reads;
        this.images = images;
        this.cleanup = cleanup;
        this.staff = staff;
        this.ids = ids;
        this.transaction = transaction;
        this.cache = cache;
    }

    @Transactional(propagation = Propagation.NEVER)
    public String create(Actor actor, String key, Draft draft, MultipartFile image) {
        long staffId = actor.access().id();
        banners.checkCreate(staffId, key);
        reads.validate(draft);
        long id = ids.nextId();
        Image uploaded = images.upload(id, staffId, image);
        try {
            transaction.executeWithoutResult(status -> {
                // 上传期间可能停售，写入前复核。唯一索引兜住并发重复请求。
                reads.validate(draft);
                banners.create(staffId, id, key, draft, uploaded);
                auditAndInvalidate(actor, "新增", id, draft.title());
            });
        } catch (RuntimeException failure) {
            cleanup.compensate(id, uploaded, failure);
            throw failure;
        }
        return Long.toString(id);
    }

    @Transactional(propagation = Propagation.NEVER)
    public void edit(Actor actor, long id, long version, Draft draft, MultipartFile image) {
        var old = banners.get(id);
        old.requireEditable(version);
        reads.validate(draft);
        long staffId = actor.access().id();
        Image uploaded = image == null ? null : images.upload(id, staffId, image);
        try {
            var job = transaction.execute(status -> {
                var current = banners.get(id);
                current.requireEditable(version);
                reads.validate(draft);
                Image saved = uploaded == null ? retained(current) : uploaded;
                banners.edit(staffId, id, version, draft, saved);
                auditAndInvalidate(actor, uploaded == null ? "编辑" : "编辑并换图", id, draft.title());
                return uploaded == null ? null : cleanup.retire(old);
            });
            cleanup.process(job);
        } catch (RuntimeException failure) {
            if (uploaded != null) {
                cleanup.compensate(id, uploaded, failure);
            }
            throw failure;
        }
    }

    private Image retained(Banner old) {
        if (!images.urls(List.of(old)).containsKey(old.id())) {
            throw new BannerFieldError("image", "原图不可用，请重新上传");
        }
        return new Image(old.imageFileId(), old.imageKey());
    }

    @Transactional
    public void visibility(Actor actor, long id, long version, boolean enabled) {
        var row = banners.get(id);
        row.checkVersion(version);
        if (enabled) {
            reads.requirePublishable(row);
        }
        banners.visibility(actor.access().id(), row, enabled);
        auditAndInvalidate(actor, enabled ? "上架" : "下架", id, row.title());
    }

    @Transactional
    public void move(Actor actor, long id, long version, Direction direction, long neighborId, long neighborVersion) {
        var row = banners.move(actor.access().id(), id, version, direction, neighborId, neighborVersion);
        auditAndInvalidate(actor, direction == Direction.UP ? "上移" : "下移", id, row.title() + " · 相邻 " + neighborId);
    }

    @Transactional(propagation = Propagation.NEVER)
    public void delete(Actor actor, long id, long version) {
        var job = transaction.execute(status -> {
            var old = banners.delete(actor.access().id(), id, version);
            auditAndInvalidate(actor, "删除", id, old.title());
            return cleanup.retire(old);
        });
        cleanup.process(job);
    }

    @Transactional
    public void interval(Actor actor, long version, int seconds) {
        if (seconds != 3 && seconds != 5) {
            throw new BannerFieldError("intervalSeconds", "轮播时间只能为 3 秒或 5 秒");
        }
        banners.interval(actor.access().id(), version, seconds);
        staff.record(actor, "首页 Banner", "修改轮播间隔", seconds + " 秒", true);
    }

    private void auditAndInvalidate(Actor actor, String action, long id, String title) {
        cache.invalidateAfterCommit(HomeCache.BANNERS);
        staff.record(actor, "首页 Banner", action, id + " · " + title, true);
    }
}
