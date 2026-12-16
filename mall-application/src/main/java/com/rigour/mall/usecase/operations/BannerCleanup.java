package com.rigour.mall.usecase.operations;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.operations.api.Banners;
import com.rigour.mall.operations.api.Banners.Banner;
import com.rigour.mall.operations.api.Banners.Image;
import com.rigour.mall.usecase.operations.BannerCleanupMapper.Job;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
public class BannerCleanup {
    private static final Logger log = LoggerFactory.getLogger(BannerCleanup.class);
    private final BannerCleanupMapper jobs;
    private final Banners banners;
    private final FileStorage files;
    private final IdGenerator ids;

    BannerCleanup(BannerCleanupMapper jobs, Banners banners, FileStorage files, IdGenerator ids) {
        this.jobs = jobs;
        this.banners = banners;
        this.files = files;
        this.ids = ids;
    }

    // 换图或删除时事件随业务事务提交，历史无归属图片禁止按键猜测删除。
    Job retire(Banner old) {
        return old.imageFileId() == null ? null : enqueue(old.id(), new Image(old.imageFileId(), old.imageKey()));
    }

    private Job enqueue(long id, Image image) {
        var job = new Job(ids.nextId(), id, image.fileId(), image.key());
        if (jobs.enqueue(job) != 1) {
            throw BizException.stateConflict("未能登记图片清理任务");
        }
        return job;
    }

    void compensate(long id, Image uploaded, RuntimeException failure) {
        try {
            process(enqueue(id, uploaded));
        } catch (RuntimeException ex) {
            // 数据库不可用时提交结果可能未知，保留对象和可核查的标识，禁止盲删。
            failure.addSuppressed(ex);
            log.error("需人工核查上传引用 bannerId={} fileId={}", id, uploaded.fileId());
        }
    }

    @Scheduled(initialDelay = 60000, fixedDelay = 60000)
    public void retry() {
        jobs.due().forEach(this::process);
    }

    void process(Job job) {
        if (job == null) {
            return;
        }
        try {
            // 条件更新领取任务，网络调用不持有事务。文件仅允许由本次上传绑定，客户端不能重新引用旧 ID。
            if (jobs.claim(job.id()) == 0) {
                return;
            }
            if (!banners.referenced(job.bannerId(), job.fileId(), job.objectKey())) {
                deleteOwned(job);
            }
            if (jobs.finish(job.id()) != 1) {
                log.warn("图片清理任务状态已变化 jobId={}", job.id());
            }
        } catch (RuntimeException ex) {
            log.warn("图片清理待重试 bannerId={} fileId={} error={}",
                    job.bannerId(), job.fileId(), ex.getClass().getSimpleName());
        }
    }

    private void deleteOwned(Job job) {
        var owner = new FileStorage.Owner(BannerImages.DOMAIN, job.bannerId());
        files.deletePublic(owner, job.fileId(), job.objectKey());
    }
}
