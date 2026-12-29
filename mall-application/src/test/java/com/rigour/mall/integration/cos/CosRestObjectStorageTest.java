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
import com.rigour.mall.foundation.FileStorage.Bucket;
import com.rigour.mall.foundation.FileStorage.Owner;
import com.rigour.mall.foundation.FileStorage.Upload;
import com.rigour.mall.foundation.FileStorage.Uploader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;

class CosRestObjectStorageTest {
    private ApplicationContextRunner profile(String profile) {
        return new ApplicationContextRunner()
                .withPropertyValues("spring.config.location=classpath:/application.yml")
                .withInitializer(context -> {
                    var env = context.getEnvironment();
                    env.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                    env.setActiveProfiles(profile);
                    new ConfigDataApplicationContextInitializer().initialize(context);
                });
    }

    @ParameterizedTest
    @CsvSource({"local,true", "dev,false", "prod,false"})
    void hasNoImplicitBucketOrUploadPrefix(String profile, boolean fixtures) {
        profile(profile).run(context -> {
            var cos = Binder.get(context.getEnvironment()).bind("mall.cos", CosProperties.class).get();
            assertThat(cos.publicBucket().bucket()).isNullOrEmpty();
            assertThat(cos.privateBucket().bucket()).isNullOrEmpty();
            assertThat(cos.publicBucket().keyPrefix()).isNullOrEmpty();
            assertThat(cos.privateBucket().keyPrefix()).isNullOrEmpty();
            assertThat(cos.publicFilePrefix()).isNullOrEmpty();
            assertThat(cos.allowFixtureReferences()).isEqualTo(fixtures);
            var storage = new CosRestObjectStorage(cos, context.getEnvironment());
            assertThatThrownBy(() -> storage.newPublicImageKey("jpg")).isInstanceOf(BizException.class);
            assertThatThrownBy(() -> storage.signPrivateGet("dev/files/a.pdf")).isInstanceOf(BizException.class);
        });
    }

    private ApplicationContextRunner configured(String profile, String prefix) {
        return profile(profile).withPropertyValues(
                "MALL_COS_PUBLIC_ENABLED=true", "MALL_COS_PRIVATE_ENABLED=true",
                "MALL_COS_PUBLIC_BUCKET=images-1234567890", "MALL_COS_PRIVATE_BUCKET=docs-1234567890",
                "MALL_COS_PUBLIC_REGION=ap-shanghai", "MALL_COS_PRIVATE_REGION=ap-guangzhou",
                "MALL_COS_PUBLIC_SECRET_ID=mock-public", "MALL_COS_PUBLIC_SECRET_KEY=mock-key",
                "MALL_COS_PRIVATE_SECRET_ID=mock-private", "MALL_COS_PRIVATE_SECRET_KEY=mock-key",
                "MALL_COS_PUBLIC_KEY_PREFIX=" + prefix + "/store/pictures",
                "MALL_COS_PUBLIC_DELIVERY_BASE_URL=https://pictures.example.test",
                "MALL_COS_PUBLIC_FILE_PREFIX=" + prefix + "/mini",
                "MALL_COS_PRIVATE_KEY_PREFIX=" + prefix + "/records");
    }

    @ParameterizedTest
    @CsvSource({"dev", "prod"})
    void usesOnlyInjectedBucketsAndPrefixesAndBeijingDay(String profile) {
        configured(profile, profile).run(context -> {
            var cos = Binder.get(context.getEnvironment()).bind("mall.cos", CosProperties.class).get();
            var deployed = new CosRestObjectStorage(cos, context.getEnvironment());
            var clock = Clock.fixed(Instant.parse("2026-12-31T16:00:00Z"), ZoneOffset.UTC);
            var storage = new CosRestObjectStorage(cos, mock(HttpClient.class), clock);
            String picture = storage.newPublicImageKey("png");
            assertThat(picture).startsWith(profile + "/store/pictures/2027/01/01/").endsWith(".png");
            assertThat(deployed.publicImageUrl(picture)).contains("https://pictures.example.test/" + picture);
            var owner = new Owner("order", 12);
            String order = storage.newFileKey(new Upload(Bucket.PRIVATE, owner, Uploader.STAFF, 3,
                    "签署文件.PDF", "application/pdf", 5));
            assertThat(order).startsWith(profile + "/records/order/2027/01/01/").endsWith(".pdf");
            assertThat(deployed.signPrivateGet(order)).startsWith(
                    "https://docs-1234567890.cos.ap-guangzhou.myqcloud.com/" + order + "?");
            assertThat(deployed.fileBucket(owner, order)).isEqualTo(Bucket.PRIVATE);
            assertThat(deployed.fileBucket(owner, order.replace("2027/01/01/", ""))).isEqualTo(Bucket.PRIVATE);
            assertThatThrownBy(() -> deployed.fileBucket(new Owner("finance", 12), order))
                    .isInstanceOf(BizException.class);
            var campaign = new Owner("promo_2027", 12);
            for (Bucket bucket : Bucket.values()) {
                String key = storage.newFileKey(new Upload(bucket, campaign, Uploader.STAFF, 3,
                        "海报.png", "image/png", 5));
                String prefix = bucket == Bucket.PUBLIC ? "/mini/" : "/records/";
                assertThat(key).startsWith(profile + prefix + "promo_2027/2027/01/01/");
                assertThat(deployed.fileBucket(campaign, key)).isEqualTo(bucket);
                assertThatThrownBy(() -> deployed.fileBucket(owner, key)).isInstanceOf(BizException.class);
            }
            assertThat(storage.newFileKey(new Upload(Bucket.PUBLIC, new Owner("banner", 1), Uploader.STAFF,
                    3, "首图.png", "image/png", 5))).startsWith(profile + "/mini/banner/2027/01/01/");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "dev/records", "dev/store/pictures"})
    void genericUploadsRequireAnIndependentPublicPrefix(String prefix) {
        configured("dev", "dev").withPropertyValues("MALL_COS_PUBLIC_FILE_PREFIX=" + prefix).run(context -> {
            var cos = Binder.get(context.getEnvironment()).bind("mall.cos", CosProperties.class).get();
            var storage = new CosRestObjectStorage(cos, context.getEnvironment());
            var upload = new Upload(Bucket.PUBLIC, new Owner("campaign", 1), Uploader.STAFF, 3,
                    "海报.png", "image/png", 5);
            assertThatThrownBy(() -> storage.newFileKey(upload)).isInstanceOf(BizException.class);
            assertThatThrownBy(() -> storage.requirePublicDomain("campaign")).isInstanceOf(BizException.class);
        });
    }

    @ParameterizedTest
    @CsvSource({"prod,dev", "dev,prod", "prod,prod-copy"})
    void refusesOtherEnvironmentOrMissingPrefixes(String profile, String prefix) {
        for (var runner : java.util.List.of(configured(profile, prefix),
                configured(profile, profile).withPropertyValues("MALL_COS_PRIVATE_KEY_PREFIX="),
                configured(profile, profile).withPropertyValues("MALL_COS_PUBLIC_FILE_PREFIX=" + prefix + "/mini"),
                configured(profile, profile).withPropertyValues("MALL_COS_PRIVATE_KEY_PREFIX=" + prefix + "/files"))) {
            runner.run(context -> {
                var cos = Binder.get(context.getEnvironment()).bind("mall.cos", CosProperties.class).get();
                assertThatThrownBy(() -> new CosRestObjectStorage(cos, context.getEnvironment()))
                        .isInstanceOf(IllegalStateException.class).hasMessageContaining("前缀");
            });
        }
    }

    @Test
    void localPreviewNeedsNoCredentialsAndCannotSignOrUpload() {
        var http = mock(HttpClient.class);
        var images = new CosBucketProperties(false, "mall-public-1234567890", "ap-beijing",
                "", "", "", "dev/catalog/listings", "https://media.example.test");
        var files = new CosBucketProperties(false, "mall-private-1234567890", "ap-beijing",
                "", "", "", "dev/mall/private", null);
        var local = new CosRestObjectStorage(new CosProperties(images, files, "dev/public", true), http, Clock.systemUTC());
        String key = "dev/catalog/listings/example.png";
        assertThat(local.publicImageUrl(key)).contains("https://media.example.test/" + key);
        assertThat(local.publicImageUrl("prod/catalog/listings/example.png")).isEmpty();
        assertThat(local.publicImageUrl("dev/mall/private/example.png")).isEmpty();
        assertThat(local.publicImageUrl("dev/catalog/listings/../private.png")).isEmpty();
        assertThatThrownBy(() -> local.newPublicImageKey("png")).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> local.putPublicImage(key, "image/png", 1, () -> new ByteArrayInputStream(new byte[1])))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> local.signPrivateGet("dev/mall/private/a.pdf")).isInstanceOf(BizException.class);
        var disabled = new CosRestObjectStorage(new CosProperties(images, files, "dev/public", false), http, Clock.systemUTC());
        assertThat(disabled.publicImageUrl(key)).isEmpty();
        verifyNoInteractions(http);
    }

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
        var storage = new CosRestObjectStorage(new CosProperties(publicBucket, privateBucket, "dev/public", false), http, clock);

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
    void quoteSealEndsAtTheOriginalDeadlineWithoutChangingPrivateFileLifetime() {
        var http = mock(HttpClient.class);
        var files = new CosBucketProperties(true, "mall-private-1234567890", "ap-beijing",
                "private-test-id", "mock-private-secret", null, "dev/files", null);
        var images = new CosBucketProperties(false, null, null, null, null, null, null, null);
        var properties = new CosProperties(images, files, null, false);
        var start = Instant.parse("2026-12-25T06:00:00Z");
        var clock = mock(Clock.class);
        when(clock.instant()).thenReturn(start);
        var storage = new CosRestObjectStorage(properties, http, clock);
        String key = "dev/files/contract/2026/12/25/12345678-1234-1234-1234-123456789abc.png";
        var end = start.plusSeconds(900);
        assertThat(storage.signQuoteSeal(key, end)).contains("%3B" + end.getEpochSecond());
        assertThat(storage.signPrivateGet(key)).contains("%3B" + start.plusSeconds(300).getEpochSecond());
        assertThat(storage.signQuoteSeal(key, start.plusSeconds(600))).contains("%3B" + start.plusSeconds(600).getEpochSecond());
        assertThatThrownBy(() -> storage.signQuoteSeal(key, end.plusSeconds(1))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> storage.signQuoteSeal(key.replace("/contract/", "/contract_signed/"), end))
                .isInstanceOf(BizException.class);
        when(clock.instant()).thenReturn(start.plusSeconds(450));
        assertThat(storage.signQuoteSeal(key, end)).contains("%3B" + end.getEpochSecond());
        when(clock.instant()).thenReturn(end);
        assertThatThrownBy(() -> storage.signQuoteSeal(key, end)).isInstanceOf(BizException.class);
        verifyNoInteractions(http);
    }

    @Test
    void readsOnlyPrivateContractSealsFromThisDeployment() throws Exception {
        var http = mock(HttpClient.class);
        var files = new CosBucketProperties(true, "mall-private-1234567890", "ap-beijing",
                "private-test-id", "mock-private-secret", null, "dev/files", null);
        var images = new CosBucketProperties(false, null, null, null, null, null, null, null);
        var storage = new CosRestObjectStorage(new CosProperties(images, files, null, false), http,
                Clock.systemUTC());
        assertThat(storage.privateFilesConfigured()).isTrue();
        var key = storage.newFileKey(new Upload(Bucket.PRIVATE, new Owner("contract", 1), Uploader.STAFF,
                2, "seal.png", "image/png", 3));
        var output = new ByteArrayOutputStream();
        for (var wrong : Set.of(key.replace("dev/", "prod/"), key.replace("/contract/", "/contract_signed/"),
                key.replace("/contract/", "/contract/../"), key + "?q=1", key + ".pdf")) {
            assertThatThrownBy(() -> storage.readContractSeal(wrong, output)).isInstanceOf(BizException.class);
        }
        verifyNoInteractions(http);
        HttpResponse<InputStream> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(new ByteArrayInputStream(new byte[]{1, 2, 3}));
        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenReturn(response);
        storage.readContractSeal(key, output);
        assertThat(output.toByteArray()).containsExactly(1, 2, 3);
    }

    @Test
    void disablesUnconfiguredAndSharedBucketsWithoutIssuingHttpRequests() {
        var http = mock(HttpClient.class);
        var disabled = new CosBucketProperties(false, null, null, null, null, null, null, null);
        var storage = new CosRestObjectStorage(new CosProperties(disabled, disabled, "dev/public", false), http, Clock.systemUTC());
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
                new CosProperties(repeated, repeated, "dev/public", false), http, Clock.systemUTC());
        assertThat(storage.privateFilesConfigured()).isFalse();
        assertThat(sameBucket.privateFilesConfigured()).isFalse();
        assertThat(sameBucket.publicImageUrl("catalog/listings/example.png")).isEmpty();
        assertThatThrownBy(() -> sameBucket.signPrivateGet("catalog/listings/example.png"))
                .isInstanceOfSatisfying(BizException.class,
                        exception -> assertThat(exception.errorCode()).isEqualTo(ErrorCode.OBJECT_STORAGE_UNAVAILABLE));
        verifyNoInteractions(http);
    }
}
