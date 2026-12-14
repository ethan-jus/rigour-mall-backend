package com.rigour.mall.usecase.catalog;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.integration.cos.CosObjectStorage;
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
    private static final long MAX_FILE_BYTES = 8L * 1024 * 1024;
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
            throw BizException.badRequest("每次请上传 1 至 10 张商品效果图");
        }

        // 全批通过本地验证后才写入 COS，避免格式错误造成部分上传。
        List<ListingImageType> types = files.stream().map(ListingImageUploads::validate).toList();
        var written = new ArrayList<UploadedListingImage>(files.size());
        Queue<String> attemptedKeys = new ConcurrentLinkedQueue<>();
        try {
            for (int start = 0; start < files.size(); start += BATCH_PARALLELISM) {
                int end = Math.min(start + BATCH_PARALLELISM, files.size());
                var wave = new ArrayList<CompletableFuture<UploadedListingImage>>(end - start);
                try {
                    for (int index = start; index < end; index++) {
                        MultipartFile file = files.get(index);
                        ListingImageType type = types.get(index);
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
                throw new BizException(ErrorCode.OBJECT_STORAGE_UNAVAILABLE, "商品效果图上传暂不可用，请稍后重试");
            }
            throw failure;
        }
    }

    @PreDestroy
    void closeWorkers() {
        workers.shutdown();
    }

    private UploadedListingImage uploadOne(MultipartFile file, ListingImageType type, Queue<String> attemptedKeys) {
        if (!uploadPermits.tryAcquire()) {
            throw new BizException(ErrorCode.OBJECT_STORAGE_UNAVAILABLE, "商品效果图上传繁忙，请稍后重试");
        }
        try {
            String key = storage.newPublicImageKey(type.extension());
            String url = storage.publicImageUrl(key).orElseThrow(() ->
                    new BizException(ErrorCode.OBJECT_STORAGE_UNAVAILABLE, "公开图片交付地址不可用"));
            // 上游可能在超时后提交成功，补偿也覆盖已发起但结果未知的对象。
            attemptedKeys.add(key);
            storage.putPublicImage(key, type.contentType(), file.getSize(), () -> open(file));
            return new UploadedListingImage(displayName(file, type), key, url, type.contentType(), file.getSize());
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

    private static ListingImageType validate(MultipartFile file) {
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new BizException(ErrorCode.PAYLOAD_TOO_LARGE, "每张商品效果图最大为 8 MiB");
        }
        ListingImageType type = ListingImageType.fromContentType(file.getContentType());
        if (file.isEmpty() || type == null) {
            throw invalidImage();
        }
        try (InputStream stream = file.getInputStream()) {
            if (!type.validContent(stream, file.getSize())) {
                throw invalidImage();
            }
        } catch (IOException unreadable) {
            throw invalidImage();
        }
        return type;
    }

    private static InputStream open(MultipartFile file) {
        try {
            return file.getInputStream();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static String displayName(MultipartFile file, ListingImageType type) {
        String provided = file.getOriginalFilename();
        if (provided == null || provided.isBlank()) {
            return "image." + type.extension();
        }
        String normalized = provided.replace('\\', '/');
        String leaf = normalized.substring(normalized.lastIndexOf('/') + 1);
        var safe = new StringBuilder();
        leaf.codePoints().limit(200).filter(point -> !Character.isISOControl(point)).forEach(safe::appendCodePoint);
        String name = safe.toString().strip();
        return name.isEmpty() ? "image." + type.extension() : name;
    }

    private static BizException invalidImage() {
        return new BizException(ErrorCode.INVALID_IMAGE, "图片内容与 JPEG、PNG 或 WebP 文件格式不符");
    }
}
