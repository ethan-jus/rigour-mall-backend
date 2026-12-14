package com.rigour.mall.integration.cos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import java.io.ByteArrayInputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CosRestObjectStorageTest {
    @Test
    void signsPublicPutAndRecomputesPrivateGetWithoutUsingPublicDeliveryHost() throws Exception {
        var http = mock(HttpClient.class);
        var clock = mock(Clock.class);
        when(clock.instant()).thenReturn(Instant.ofEpochSecond(1557989156),
                Instant.ofEpochSecond(1557989160), Instant.ofEpochSecond(1557989161));
        HttpResponse<Void> upstream = mock(HttpResponse.class);
        when(upstream.statusCode()).thenReturn(200);
        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenReturn(upstream);

        var publicBucket = new CosBucketProperties(true, "mall-public-1234567890", "ap-beijing",
                "public-test-id", "mock-public-secret", "public+test/session", "catalog/listings",
                "https://media.example.test/public");
        var privateBucket = new CosBucketProperties(true, "mall-private-1234567890", "ap-beijing",
                "private-test-id", "mock-private-secret", "private+test/session", "mall/private", null);
        var storage = new CosRestObjectStorage(new CosProperties(publicBucket, privateBucket, false), http, clock);

        String key = "catalog/listings/example.png";
        storage.putPublicImage(key, "image/png", 3, () -> new ByteArrayInputStream(new byte[]{1, 2, 3}));
        var captured = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(captured.capture(), any(HttpResponse.BodyHandler.class));
        HttpRequest put = captured.getValue();
        assertThat(put.method()).isEqualTo("PUT");
        assertThat(put.uri().toASCIIString()).isEqualTo(
                "https://mall-public-1234567890.cos.ap-beijing.myqcloud.com/" + key);
        assertThat(put.bodyPublisher().orElseThrow().contentLength()).isEqualTo(3);
        assertThat(put.headers().firstValue("Authorization")).contains(
                "q-sign-algorithm=sha1&q-ak=public-test-id&q-sign-time=1557989151;1557989456"
                        + "&q-key-time=1557989151;1557989456&q-header-list=content-length;content-type;host"
                        + "&q-url-param-list=&q-signature=31c2e6c99b53d230489e7dd36fcb0417b644068e");
        assertThat(put.headers().firstValue("x-cos-security-token")).contains("public+test/session");
        assertThat(storage.publicImageUrl(key)).contains("https://media.example.test/public/" + key);
        assertThat(storage.publicImageUrl("mall/private/测试.png")).isEmpty();
        assertThat(storage.publicImageUrl("catalog/listings/../private.png")).isEmpty();

        String first = storage.signPrivateGet("mall/private/测试.png");
        String second = storage.signPrivateGet("mall/private/测试.png");
        assertThat(first).startsWith(
                "https://mall-private-1234567890.cos.ap-beijing.myqcloud.com/mall/private/%E6%B5%8B%E8%AF%95.png?")
                .contains("q-signature=4c140f7d71b98aa23c28ebb7ed935cd54c3bd1ca",
                        "x-cos-security-token=private%2Btest%2Fsession")
                .doesNotContain("media.example.test", "mock-private-secret");
        assertThat(second).isNotEqualTo(first).contains("q-sign-time=1557989156%3B1557989461");
        assertThatThrownBy(() -> storage.signPrivateGet(key))
                .isInstanceOfSatisfying(BizException.class,
                        exception -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.INVALID_PARAMETER));
    }

    @Test
    void disablesUnconfiguredAndSharedBucketsWithoutIssuingHttpRequests() {
        var http = mock(HttpClient.class);
        var disabled = new CosBucketProperties(false, null, null, null, null, null, null, null);
        var storage = new CosRestObjectStorage(new CosProperties(disabled, disabled, false), http, Clock.systemUTC());
        assertThatThrownBy(() -> storage.newPublicImageKey("png"))
                .isInstanceOfSatisfying(BizException.class,
                        exception -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.OBJECT_STORAGE_UNAVAILABLE));
        assertThat(storage.publicImageUrl("catalog/listings/example.png")).isEmpty();
        assertThatThrownBy(() -> storage.signPrivateGet("mall/private/example.png"))
                .isInstanceOfSatisfying(BizException.class,
                        exception -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.OBJECT_STORAGE_UNAVAILABLE));

        var repeated = new CosBucketProperties(true, "mall-test-1234567890", "ap-beijing", "mock-id",
                "mock-secret", null, "catalog/listings", "https://media.example.test");
        var sameBucket = new CosRestObjectStorage(
                new CosProperties(repeated, repeated, false), http, Clock.systemUTC());
        assertThat(sameBucket.publicImageUrl("catalog/listings/example.png")).isEmpty();
        assertThatThrownBy(() -> sameBucket.signPrivateGet("catalog/listings/example.png"))
                .isInstanceOfSatisfying(BizException.class,
                        exception -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.OBJECT_STORAGE_UNAVAILABLE));
        verifyNoInteractions(http);
    }
}
