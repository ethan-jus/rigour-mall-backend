package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.SaleError;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.usecase.media.UploadType;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/** 处理后台在售商品效果图的格式校验及批量上传。 */
@Service
public final class ListingImageUploads {
    private static final int MAX_FILES = 10;
    private static final int BATCH_PARALLELISM = 4;
    private static final int MAX_ACTIVE_UPLOADS = 12;
    private static final Logger log = LoggerFactory.getLogger(ListingImageUploads.class);

    private final CosObjectStorage storage;
    private final ManageListings listingPermissions;
    private final StaffPlatform staff;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final Semaphore uploadPermits = new Semaphore(MAX_ACTIVE_UPLOADS);

    public ListingImageUploads(CosObjectStorage storage, ManageListings listingPermissions, StaffPlatform staff) {
        this.storage = storage;
        this.listingPermissions = listingPermissions;
        this.staff = staff;
    }

    /**
     * 验证本批图片后上传到公开 COS，按请求中的顺序返回。
     *
     * @param actor 当前已登录后台的员工及其权限
     * @param files 本批图片的文件部件
     * @return 已上传的图片和公开预览信息
     */
    public List<UploadedListingImage> upload(Actor actor, List<MultipartFile> files) {
        listingPermissions.requireImageUpload(actor);
        if (files.isEmpty() || files.size() > MAX_FILES) {
            throw SaleError.LISTING_UPLOAD_COUNT_INVALID.field("files");
        }

        // 全批通过本地验证后才写入 COS，避免格式错误造成部分上传。
        List<UploadType> types = new ArrayList<>(files.size());
        for (int i = 0; i < files.size(); i++) {
            try {
                types.add(UploadType.validate(files.get(i), false));
            } catch (BizException invalid) {
                String field = "files[" + i + "]";
                SaleError reason = switch (invalid.errorCode()) {
                    case INVALID_PARAMETER -> SaleError.LISTING_UPLOAD_FILE_INVALID;
                    case PAYLOAD_TOO_LARGE -> SaleError.LISTING_UPLOAD_TOO_LARGE;
                    case INVALID_IMAGE -> SaleError.LISTING_UPLOAD_FORMAT_INVALID;
                    default -> throw invalid;
                };
                throw reason.field(field, reason.detail().formatted(i + 1, invalid.getMessage()));
            }
        }
        var written = new ArrayList<UploadedListingImage>(files.size());
        Queue<String> attemptedKeys = new ConcurrentLinkedQueue<>();
        try {
            for (int start = 0; start < files.size(); start += BATCH_PARALLELISM) {
                int end = Math.min(start + BATCH_PARALLELISM, files.size());
                var wave = new ArrayList<CompletableFuture<UploadedListingImage>>(end - start);
                try {
                    for (int index = start; index < end; index++) {
                        MultipartFile file = files.get(index);
                        UploadType type = types.get(index);
                        wave.add(CompletableFuture.supplyAsync(() -> uploadOne(file, type, attemptedKeys), workers));
                    }
                } finally {
                    // 等本轮全部上游请求结束后再处理失败，避免删除仍在上传的对象。
                    await(wave);
                }
                wave.forEach(task -> written.add(task.join()));
            }
            staff.record(actor, "在售商品", "上传商品效果图", "上传 " + written.size() + " 张", true);
            return List.copyOf(written);
        } catch (RuntimeException failure) {
            discardAttempted(List.copyOf(attemptedKeys));
            if (failure instanceof RejectedExecutionException) {
                throw SaleError.LISTING_UPLOAD_REJECTED.exception();
            }
            if (failure instanceof BizException biz && (biz.errorCode() == ErrorCode.OBJECT_STORAGE_UNAVAILABLE
                    || biz.errorCode() == ErrorCode.OBJECT_STORAGE_UPSTREAM_FAILURE)) {
                throw biz.errorCode() == ErrorCode.OBJECT_STORAGE_UPSTREAM_FAILURE
                        ? SaleError.LISTING_UPLOAD_UPSTREAM_FAILURE.exception(biz)
                        : SaleError.LISTING_UPLOAD_UNAVAILABLE.exception(biz);
            }
            throw failure;
        }
    }

    @PreDestroy
    void closeWorkers() {
        workers.shutdown();
    }

    private UploadedListingImage uploadOne(MultipartFile file, UploadType type, Queue<String> attemptedKeys) {
        if (!uploadPermits.tryAcquire()) {
            throw SaleError.LISTING_UPLOAD_BUSY.exception();
        }
        try {
            String key = storage.newPublicImageKey(type.extension());
            String url = storage.publicImageUrl(key).orElseThrow(() ->
                    SaleError.LISTING_PREVIEW_UNAVAILABLE.exception());
            // 上游可能在超时后提交成功，补偿也覆盖已发起但结果未知的对象。
            attemptedKeys.add(key);
            storage.putPublicImage(key, type.contentType(), file.getSize(), () -> open(file));
            return new UploadedListingImage(type.displayName(file), key, url, type.contentType(), file.getSize());
        } finally {
            uploadPermits.release();
        }
    }

    private void discardAttempted(List<String> keys) {
        for (int start = 0; start < keys.size(); start += BATCH_PARALLELISM) {
            int end = Math.min(start + BATCH_PARALLELISM, keys.size());
            try {
                var wave = keys.subList(start, end).stream()
                        .map(key -> CompletableFuture.runAsync(() -> storage.discardPublicImage(key), workers))
                        .toList();
                await(wave);
            } catch (RuntimeException failure) {
                log.warn("商品效果图批量补偿未完成 errorType={}", failure.getClass().getSimpleName());
            }
        }
    }

    private static void await(List<? extends CompletableFuture<?>> wave) {
        try {
            CompletableFuture.allOf(wave.toArray(CompletableFuture[]::new)).join();
        } catch (CompletionException failure) {
            if (failure.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw failure;
        }
    }

    private static InputStream open(MultipartFile file) {
        try {
            return file.getInputStream();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
