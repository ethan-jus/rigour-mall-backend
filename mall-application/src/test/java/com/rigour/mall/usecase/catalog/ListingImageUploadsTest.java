package com.rigour.mall.usecase.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.integration.cos.CosObjectStorage;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

class ListingImageUploadsTest {
    @Test
    void compensatesOnlyAfterConcurrentAttemptsSettleAndSkipsTheNextWave() {
        var storage = mock(CosObjectStorage.class);
        var actor = mock(Actor.class);
        var upload = new ListingImageUploads(storage, mock(ManageListings.class), mock(StaffPlatform.class));
        var sequence = new AtomicInteger();
        var active = new AtomicInteger();
        var maxActive = new AtomicInteger();
        var compensated = new AtomicInteger();
        var fourStarted = new CountDownLatch(4);
        when(storage.newPublicImageKey("png")).thenAnswer(
                ignored -> "catalog/listings/test-" + sequence.incrementAndGet() + ".png");
        when(storage.publicImageUrl(anyString())).thenAnswer(
                call -> Optional.of("https://media.example.test/" + call.getArgument(0)));
        doAnswer(call -> {
            int now = active.incrementAndGet();
            maxActive.accumulateAndGet(now, Math::max);
            fourStarted.countDown();
            try {
                assertThat(fourStarted.await(5, TimeUnit.SECONDS)).isTrue();
                if (call.getArgument(0, String.class).endsWith("test-1.png")) {
                    throw new BizException(ErrorCode.OBJECT_STORAGE_UPSTREAM_FAILURE, "测试上游拒绝");
                }
                return null;
            } finally {
                active.decrementAndGet();
            }
        }).when(storage).putPublicImage(anyString(), anyString(), anyLong(), any());
        doAnswer(call -> {
            assertThat(active.get()).isZero();
            compensated.incrementAndGet();
            return null;
        }).when(storage).discardPublicImage(anyString());

        byte[] png = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAusB9YgdVd0AAAAASUVORK5CYII=");
        List<MultipartFile> files = IntStream.range(0, 5)
                .mapToObj(index -> (MultipartFile) new MockMultipartFile("files", "image-" + index + ".png",
                        "image/png", png))
                .toList();
        try {
            assertThatThrownBy(() -> upload.upload(actor, files))
                    .isInstanceOfSatisfying(BizException.class, exception ->
                            assertThat(exception.errorCode()).isEqualTo(ErrorCode.OBJECT_STORAGE_UPSTREAM_FAILURE));
            assertThat(maxActive.get()).isEqualTo(4);
            assertThat(sequence.get()).isEqualTo(4);
            assertThat(compensated.get()).isEqualTo(4);
        } finally {
            upload.closeWorkers();
        }
    }
}
