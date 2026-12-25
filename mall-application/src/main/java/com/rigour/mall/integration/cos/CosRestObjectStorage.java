package com.rigour.mall.integration.cos;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.FileStorage.Bucket;
import com.rigour.mall.foundation.FileStorage.Owner;
import com.rigour.mall.foundation.FileStorage.Upload;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** 商城 COS 传输与签名。商品图和业务文件使用独立的对象键范围。 */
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
    private static final DateTimeFormatter BUSINESS_DAY = DateTimeFormatter.ofPattern("uuuu/MM/dd", Locale.ROOT)
            .withZone(ZoneId.of("Asia/Shanghai"));
    // 已入库的旧键没有日期段。新键与旧键均限定在同一业务目录内。
    private static final Pattern FILE_NAME = Pattern.compile(
            "(?:[0-9]{4}/(?:0[1-9]|1[0-2])/(?:0[1-9]|[12][0-9]|3[01])/)?"
                    + "[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}(?:[.][a-z0-9]{1,10})?");
    private static final Pattern SECRET_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Set<String> INLINE_IMAGES = Set.of("image/jpeg", "image/png", "image/webp", "image/gif");
    private static final Set<String> PUBLIC_EXTENSIONS = Set.of("jpg", "png", "webp");

    private final CosProperties properties;
    private final HttpClient http;
    private final Clock clock;
    private final URI publicEndpoint;
    private final URI publicDelivery;
    private final URI privateEndpoint;

    @Autowired
    CosRestObjectStorage(CosProperties properties, Environment environment) {
        this(properties, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).version(HttpClient.Version.HTTP_1_1).build(),
                Clock.systemUTC());
        for (String profile : environment.getActiveProfiles()) {
            if ("prod".equals(profile) || "dev".equals(profile)) {
                validateDeployment(profile);
            }
        }
    }

    /** 已启用的存储必须显式配置，根目录首段需与当前部署环境一致。 */
    private void validateDeployment(String profile) {
        if (properties.allowFixtureReferences()) {
            throw new IllegalStateException("部署环境不允许跳过 COS 文件校验");
        }
        var images = properties.publicBucket();
        var files = properties.privateBucket();
        if (images.enabled()) {
            requireEnvironmentPrefix(profile, images.keyPrefix());
            if (!properties.miniDisplayDomains().isEmpty() || matches(PREFIX, properties.publicFilePrefix())) {
                requireEnvironmentPrefix(profile, properties.publicFilePrefix());
            }
            if (publicEndpoint == null || publicDelivery == null) {
                throw new IllegalStateException("请检查当前环境的 COS 公桶配置和交付域名");
            }
        }
        if (files.enabled()) {
            requireEnvironmentPrefix(profile, files.keyPrefix());
            if (privateEndpoint == null) {
                throw new IllegalStateException("请检查当前环境的 COS 私桶配置");
            }
        }
    }

    private static void requireEnvironmentPrefix(String profile, String prefix) {
        if (!matches(PREFIX, prefix) || !prefix.strip().startsWith(profile + "/")) {
            throw new IllegalStateException("COS 目录前缀缺失或与部署环境不一致");
        }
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
        return datedKey(properties.publicBucket().keyPrefix().strip() + "/", extension);
    }

    /** 仅允许从服务端选择财务子目录。 */
    String financeKey(String module, String extension) {
        if (!Set.of("invoice", "payable", "receivable").contains(module) || privateEndpoint == null) {
            throw unavailable();
        }
        return datedKey(properties.privateBucket().keyPrefix().strip() + "/" + module + "/", extension);
    }

    private String datedKey(String directory, String extension) {
        return directory + BUSINESS_DAY.format(clock.instant()) + "/" + UUID.randomUUID()
                + (extension.matches("[a-z0-9]{1,10}") ? "." + extension : "");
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
        put(bucket, publicEndpoint, objectKey, contentType, sizeBytes, content);
    }

    void requirePublicDomain(String domain) {
        requirePublicConfigured();
        if (!properties.miniDisplayDomains().contains(domain) || !matches(PREFIX, properties.publicFilePrefix())) {
            throw unavailable();
        }
    }

    String newFileKey(Upload upload) {
        if (upload.bucket() == Bucket.PUBLIC && !properties.miniDisplayDomains().contains(upload.owner().domain())) {
            throw BizException.badRequest("该业务未配置为小程序公开展示，请使用私桶");
        }
        String directory = directory(upload.bucket(), upload.owner());
        if (directory == null) {
            throw unavailable();
        }
        String name = upload.originalName();
        int dot = name.lastIndexOf('.');
        String extension = dot > 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        return datedKey(directory, extension);
    }

    Bucket fileBucket(Owner owner, String key) {
        for (Bucket bucket : Bucket.values()) {
            String prefix = directory(bucket, owner);
            if (prefix != null && key != null && key.startsWith(prefix)
                    && FILE_NAME.matcher(key.substring(prefix.length())).matches()) {
                return bucket;
            }
        }
        throw BizException.notFound("文件不存在或不属于当前业务");
    }

    // 数据库只存相对键。目录须互不冲突，避免配置错误时把私有文件识别为公有文件。
    private String directory(Bucket bucket, Owner owner) {
        return directory(bucket, owner.domain());
    }

    private String directory(Bucket bucket, String domain) {
        String open = properties.publicFilePrefix();
        String restricted = properties.privateBucket().keyPrefix();
        String root = bucket == Bucket.PUBLIC ? open : restricted;
        if (!matches(PREFIX, root) || (open != null && restricted != null && open.strip().equals(restricted.strip()))
                || root.strip().equals(properties.publicBucket().keyPrefix())) {
            return null;
        }
        return root.strip() + "/" + domain + "/";
    }

    @Override
    public boolean privateFilesConfigured() {
        return privateEndpoint != null && directory(Bucket.PRIVATE, "contract") != null;
    }

    @Override
    public void readContractSeal(String objectKey, OutputStream target) {
        requireContractSeal(objectKey);
        getFile(Bucket.PRIVATE, objectKey, target);
    }

    private void requireContractSeal(String objectKey) {
        if (!privateFilesConfigured()) {
            throw unavailable();
        }
        var prefix = directory(Bucket.PRIVATE, "contract");
        if (objectKey == null || !objectKey.startsWith(prefix) || !objectKey.endsWith(".png")
                || !FILE_NAME.matcher(objectKey.substring(prefix.length())).matches()) {
            throw BizException.stateConflict("合同电子章引用无效，请联系管理员");
        }
    }

    String fileUrl(Bucket bucket, String key) {
        if (bucket == Bucket.PRIVATE) {
            return signPrivateGet(key);
        }
        requirePublicConfigured();
        return objectUri(publicDelivery, key).toASCIIString();
    }

    void putFile(Bucket bucket, String key, String mime, long size, InputStream stream) {
        put(credentials(bucket), origin(bucket), key, mime, size, () -> stream);
    }

    void getFile(Bucket bucket, String key, OutputStream destination) {
        URI uri = objectUri(origin(bucket), key);
        var request = request(uri, key, "GET", Map.of("host", uri.getHost()), credentials(bucket)).GET().build();
        exchange(request, destination);
    }

    void deleteFile(Bucket bucket, String key) {
        delete(credentials(bucket), origin(bucket), key);
    }

    private CosBucketProperties credentials(Bucket bucket) {
        return bucket == Bucket.PUBLIC ? properties.publicBucket() : properties.privateBucket();
    }

    private URI origin(Bucket bucket) {
        if (bucket == Bucket.PUBLIC) {
            requirePublicConfigured();
            return publicEndpoint;
        }
        if (privateEndpoint == null) {
            throw unavailable();
        }
        return privateEndpoint;
    }

    private void put(CosBucketProperties bucket, URI endpoint, String key, String mime, long size,
                     Supplier<InputStream> content) {
        var body = HttpRequest.BodyPublishers.fromPublisher(HttpRequest.BodyPublishers.ofInputStream(content), size);
        URI uri = objectUri(endpoint, key);
        // Content-Length 由 JDK 根据已知发布长度生成，签名使用同一长度。
        var headers = Map.of("host", uri.getHost(), "content-type", mime, "content-length", Long.toString(size));
        var request = request(uri, key, "PUT", headers, bucket).header("Content-Type", mime).PUT(body);
        if (!INLINE_IMAGES.contains(mime)) {
            request.header("Content-Disposition", "attachment");
        }
        exchange(request.build(), null);
    }

    private void delete(CosBucketProperties bucket, URI endpoint, String key) {
        URI uri = objectUri(endpoint, key);
        var request = request(uri, key, "DELETE", Map.of("host", uri.getHost()), bucket).DELETE().build();
        exchange(request, null);
    }

    @Override
    public void discardPublicImage(String objectKey) {
        try {
            requirePublicConfigured();
            CosBucketProperties bucket = properties.publicBucket();
            requireKey(objectKey, bucket);
            delete(bucket, publicEndpoint, objectKey);
        } catch (BizException exception) {
            log.warn("商品效果图上传补偿未完成 code={}", exception.errorCode());
        }
    }

    @Override
    public String signPrivateGet(String objectKey) {
        return privateGet(objectKey, clock.instant(), SIGN_LIFETIME_SECONDS);
    }

    @Override
    public String signQuoteSeal(String objectKey, Instant quoteExpiresAt) {
        requireContractSeal(objectKey);
        var now = clock.instant();
        long seconds = quoteExpiresAt.getEpochSecond() - now.getEpochSecond();
        if (seconds <= 0 || seconds > 900) {
            throw BizException.stateConflict("账期报价有效期异常，请重新预结算");
        }
        return privateGet(objectKey, now, seconds);
    }

    private String privateGet(String objectKey, Instant now, long seconds) {
        if (privateEndpoint == null) {
            throw unavailable();
        }
        CosBucketProperties bucket = properties.privateBucket();
        requireKey(objectKey, bucket);
        URI uri = objectUri(privateEndpoint, objectKey);
        String signature = CosSigning.presignedGetQuery("/" + objectKey, uri.getHost(), bucket,
                now, seconds);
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

    private void exchange(HttpRequest request, OutputStream destination) {
        try {
            if (destination == null) {
                int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
                if (status != 404 || !"DELETE".equals(request.method())) {
                    requireSuccess(request, status);
                }
                return;
            }
            var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream content = response.body()) {
                if (response.statusCode() == 404) {
                    throw BizException.notFound("文件内容不存在");
                }
                requireSuccess(request, response.statusCode());
                content.transferTo(destination);
            }
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof BizException biz) {
                throw biz;
            }
            log.warn("COS 传输失败 operation={} errorType={}",
                    request.method(), exception.getClass().getSimpleName());
            throw upstreamFailure();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw upstreamFailure();
        }
    }

    private static void requireSuccess(HttpRequest request, int status) {
        if (status < 200 || status >= 300) {
            log.warn("COS 请求失败 operation={} upstreamStatus={}", request.method(), status);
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
            throw BizException.badRequest("对象键格式错误");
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
