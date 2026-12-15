package com.rigour.mall.integration.cos;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** 通过腾讯云 REST API 上传公开商品图片，并为已授权的私有对象生成短时链接。 */
@Component
final class CosRestObjectStorage implements CosObjectStorage {
    private static final Logger log = LoggerFactory.getLogger(CosRestObjectStorage.class);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration CLEANUP_TIMEOUT = Duration.ofSeconds(3);
    private static final long SIGN_LIFETIME_SECONDS = 300;
    private static final Pattern BUCKET_NAME = Pattern.compile("[a-z0-9][a-z0-9-]{0,45}-[0-9]{5,15}");
    private static final Pattern REGION = Pattern.compile("[a-z]{2}(?:-[a-z0-9]+)+");
    private static final Pattern PREFIX = Pattern.compile("[A-Za-z0-9_-]+(?:/[A-Za-z0-9_-]+)*");
    private static final Pattern KEY = Pattern.compile("[\\p{L}\\p{N}_-][\\p{L}\\p{N}._/-]{0,511}");
    private static final Pattern SECRET_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Set<String> PUBLIC_EXTENSIONS = Set.of("jpg", "png", "webp");

    private final CosProperties properties;
    private final HttpClient http;
    private final Clock clock;
    private final URI publicEndpoint;
    private final URI publicDelivery;
    private final URI privateEndpoint;

    @Autowired
    CosRestObjectStorage(CosProperties properties) {
        this(properties, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).version(HttpClient.Version.HTTP_1_1).build(),
                Clock.systemUTC());
    }

    CosRestObjectStorage(CosProperties properties, HttpClient http, Clock clock) {
        this.properties = properties;
        this.http = http;
        this.clock = clock;

        var images = properties.publicBucket();
        var files = properties.privateBucket();
        boolean sharesBucket = matches(BUCKET_NAME, images.bucket()) && matches(BUCKET_NAME, files.bucket())
                && images.bucket().strip().equals(files.bucket().strip());
        publicEndpoint = sharesBucket ? null : endpoint(images);
        privateEndpoint = sharesBucket ? null : endpoint(files);
        // 本地允许预览已有商品图，上传和私有附件签名仍要求有效凭据。
        boolean localPreview = !images.enabled() && properties.allowFixtureReferences()
                && !sharesBucket && matches(PREFIX, images.keyPrefix());
        publicDelivery = publicEndpoint != null || localPreview ? parseDelivery(images.deliveryBaseUrl()) : null;
    }

    @Override
    public String newPublicImageKey(String extension) {
        requirePublicConfigured();
        if (!PUBLIC_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持该公开图片扩展名");
        }
        return properties.publicBucket().keyPrefix().strip() + "/" + UUID.randomUUID() + "." + extension;
    }

    @Override
    public void requirePublicImageReference(String objectKey) {
        if (!properties.publicBucket().enabled() && properties.allowFixtureReferences()) {
            return;
        }
        requirePublicConfigured();
        requireKey(objectKey == null ? null : objectKey.strip(), properties.publicBucket());
    }

    @Override
    public Optional<String> publicImageUrl(String objectKey) {
        if (publicDelivery == null || !keyAllowed(objectKey, properties.publicBucket())) {
            return Optional.empty();
        }
        return Optional.of(objectUri(publicDelivery, objectKey).toASCIIString());
    }

    @Override
    public void putPublicImage(String objectKey, String contentType, long sizeBytes, Supplier<InputStream> content) {
        requirePublicConfigured();
        CosBucketProperties bucket = properties.publicBucket();
        requireKey(objectKey, bucket);
        HttpRequest.BodyPublisher body =
                HttpRequest.BodyPublishers.fromPublisher(HttpRequest.BodyPublishers.ofInputStream(content), sizeBytes);
        URI uri = objectUri(publicEndpoint, objectKey);
        // Content-Length 由 JDK 根据已知发布长度生成，签名使用同一长度。
        var headers = Map.of("host", uri.getHost(), "content-type", contentType,
                "content-length", Long.toString(sizeBytes));
        HttpRequest.Builder request = request(uri, objectKey, "PUT", headers, bucket)
                .header("Content-Type", contentType).PUT(body);
        exchange(request.build(), false);
    }

    @Override
    public void discardPublicImage(String objectKey) {
        try {
            requirePublicConfigured();
            CosBucketProperties bucket = properties.publicBucket();
            requireKey(objectKey, bucket);
            URI uri = objectUri(publicEndpoint, objectKey);
            HttpRequest request = request(uri, objectKey, "DELETE", Map.of("host", uri.getHost()), bucket)
                    .DELETE().build();
            exchange(request, true);
        } catch (BizException exception) {
            log.warn("商品效果图上传补偿未完成 code={}", exception.errorCode());
        }
    }

    @Override
    public String signPrivateGet(String objectKey) {
        if (privateEndpoint == null) {
            throw unavailable();
        }
        CosBucketProperties bucket = properties.privateBucket();
        requireKey(objectKey, bucket);
        URI uri = objectUri(privateEndpoint, objectKey);
        String signature = CosSigning.presignedGetQuery("/" + objectKey, uri.getHost(), bucket,
                clock.instant(), SIGN_LIFETIME_SECONDS);
        return uri.toASCIIString() + "?" + signature;
    }

    private HttpRequest.Builder request(URI uri, String objectKey, String method,
                                        Map<String, String> headers, CosBucketProperties bucket) {
        String signature = CosSigning.authorization(method, "/" + objectKey, headers, bucket,
                clock.instant(), SIGN_LIFETIME_SECONDS);
        Duration timeout = "DELETE".equals(method) ? CLEANUP_TIMEOUT : REQUEST_TIMEOUT;
        var request = HttpRequest.newBuilder(uri).timeout(timeout).header("Authorization", signature);
        if (bucket.sessionToken() != null && !bucket.sessionToken().isBlank()) {
            request.header("x-cos-security-token", bucket.sessionToken().strip());
        }
        return request;
    }

    private void exchange(HttpRequest request, boolean cleanup) {
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.discarding());
            int status = response.statusCode();
            if ((status < 200 || status >= 300) && !(cleanup && status == 404)) {
                log.warn("商品图片 COS 请求失败 operation={} upstreamStatus={}", request.method(), status);
                throw upstreamFailure();
            }
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof BizException biz) {
                throw biz;
            }
            log.warn("商品图片 COS 传输失败 operation={} errorType={}",
                    request.method(), exception.getClass().getSimpleName());
            throw upstreamFailure();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw upstreamFailure();
        }
    }

    private void requirePublicConfigured() {
        if (publicEndpoint == null || publicDelivery == null) {
            throw unavailable();
        }
    }

    private static URI endpoint(CosBucketProperties role) {
        if (!role.enabled() || !matches(BUCKET_NAME, role.bucket()) || !matches(REGION, role.region())
                || !matches(PREFIX, role.keyPrefix()) || !matches(SECRET_ID, role.secretId())
                || role.secretKey() == null || role.secretKey().isBlank() || unsafeHeader(role.sessionToken())) {
            return null;
        }
        return URI.create("https://" + role.bucket().strip() + ".cos." + role.region().strip() + ".myqcloud.com");
    }

    private static boolean unsafeHeader(String value) {
        return value != null && value.chars().anyMatch(character -> character < 32 || character > 126);
    }

    private static URI parseDelivery(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            URI candidate = URI.create(value.strip());
            if (!"https".equalsIgnoreCase(candidate.getScheme()) || candidate.getHost() == null
                    || candidate.getRawUserInfo() != null || candidate.getRawQuery() != null
                    || candidate.getRawFragment() != null || !candidate.normalize().equals(candidate)) {
                return null;
            }
            return candidate;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static URI objectUri(URI origin, String key) {
        try {
            // 路径对象负责按 URI 规则编码 Unicode 和路径字符，避免对已编码值再次转义。
            String suffix = new URI(null, null, "/" + key, null).toASCIIString();
            return URI.create(origin.toASCIIString().replaceFirst("/+$", "") + suffix);
        } catch (URISyntaxException exception) {
            throw BizException.badRequest("图片对象键格式错误");
        }
    }

    private static void requireKey(String objectKey, CosBucketProperties bucket) {
        if (!keyAllowed(objectKey, bucket)) {
            throw BizException.badRequest("对象键不属于允许的 COS 路径");
        }
    }

    private static boolean keyAllowed(String key, CosBucketProperties bucket) {
        return key != null && KEY.matcher(key).matches() && key.startsWith(bucket.keyPrefix().strip() + "/")
                && !key.endsWith("/") && !key.contains("//") && !key.contains("/../")
                && !key.endsWith("/..") && !key.contains("/./") && !key.endsWith("/.");
    }

    private static boolean matches(Pattern pattern, String value) {
        return value != null && pattern.matcher(value.strip()).matches();
    }

    private static BizException unavailable() {
        return new BizException(ErrorCode.OBJECT_STORAGE_UNAVAILABLE, "当前对象存储未配置或未启用");
    }

    private static BizException upstreamFailure() {
        return new BizException(ErrorCode.OBJECT_STORAGE_UPSTREAM_FAILURE, "对象存储暂未完成操作，请稍后重试");
    }
}
