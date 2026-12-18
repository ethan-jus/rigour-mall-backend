package com.rigour.mall.integration.club;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 仅用于俱乐部建档。选择单一服务商，禁止自动转用其他计费服务。 */
@Component
public final class ClubGeocoder {
    public record Result(String coordCode, String message) {}
    private record Lookup(long expires, CompletableFuture<Result> result) {}
    private static final Result FAILED = new Result(null, "暂未获取坐标，请核对详细地址或地图服务配置");
    private final LinkedHashMap<String, Lookup> cache = new LinkedHashMap<>();
    private final ObjectMapper json;
    private final String provider;
    private final String key;
    private final HttpClient client;

    @Autowired
    public ClubGeocoder(ObjectMapper json,
            @Value("${mall.clubs.geocoding.provider:tianditu}") String provider,
            @Value("${mall.clubs.geocoding.tianditu-key:${MALL_CLUBS_GEOCODING_TIANDITU_KEY:}}") String tianditu,
            @Value("${mall.clubs.geocoding.amap-key:${MALL_CLUBS_GEOCODING_AMAP_KEY:}}") String amap) {
        this(json, provider, tianditu, amap, HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build());
    }

    ClubGeocoder(ObjectMapper json, String provider, String tianditu, String amap, HttpClient client) {
        this.json = json;
        this.provider = provider.strip().toLowerCase(Locale.ROOT);
        this.key = switch (this.provider) {
            case "tianditu" -> tianditu.strip();
            case "amap" -> amap.strip();
            default -> "";
        };
        this.client = client;
    }

    public Result resolve(String region, String detail) {
        if (key.isEmpty()) return new Result(null, "地图服务未配置，暂无法获取坐标");
        String line = detail.strip();
        // 详细地址可能包含完整区划，或者重复了末尾的区、县名。
        int common = Math.min(region.length(), line.length());
        while (common > 0 && !region.endsWith(line.substring(0, common))) common--;
        String address = region + line.substring(common);
        if (common == line.length()) return FAILED;
        // 预览和保存复用同一请求。仅短时内存缓存，不把地址或带密钥的 URL 写入日志。
        Lookup lookup;
        boolean owner = false;
        synchronized (cache) {
            long now = System.nanoTime();
            cache.values().removeIf(entry -> now >= entry.expires());
            lookup = cache.get(address);
            if (lookup == null) {
                if (cache.size() >= 256) cache.pollFirstEntry();
                lookup = new Lookup(now + Duration.ofMinutes(5).toNanos(), new CompletableFuture<>());
                cache.put(address, lookup);
                owner = true;
            }
        }
        if (owner) {
            Result result = fetch(address);
            lookup.result().complete(result);
            if (result.coordCode() == null) {
                synchronized (cache) {
                    cache.replace(address, lookup, new Lookup(System.nanoTime() + Duration.ofSeconds(15).toNanos(), lookup.result()));
                }
            }
        }
        return lookup.result().join();
    }

    private Result fetch(String address) {
        try {
            String url = provider.equals("tianditu")
                    ? "https://api.tianditu.gov.cn/geocoder?ds=" + encode(json.writeValueAsString(Map.of("keyWord", address))) + "&tk=" + encode(key)
                    : "https://restapi.amap.com/v3/geocode/geo?address=" + encode(address) + "&output=json&key=" + encode(key);
            var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(4)).GET().build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) return FAILED;
            JsonNode root = json.readTree(response.body());
            String status = root.path("status").asString("");
            if (provider.equals("tianditu") && "0".equals(status)) {
                var location = root.path("location");
                return coordinate(location.path("lon").asString(""), location.path("lat").asString(""));
            }
            if (provider.equals("amap") && "1".equals(status)) {
                var hits = root.path("geocodes");
                if (!hits.isArray() || hits.size() != 1) return FAILED;
                var point = hits.get(0).path("location").asString("").split(",", -1);
                if (point.length == 2) return coordinate(point[0], point[1]);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException ignored) {
            // HTTP 客户端异常可能含请求参数，不向外传递异常文本。
        }
        return FAILED;
    }

    private Result coordinate(String longitude, String latitude) {
        if (!longitude.matches("[0-9]{1,3}([.][0-9]{1,16})?") || !latitude.matches("[0-9]{1,2}([.][0-9]{1,16})?")) return FAILED;
        var lon = new BigDecimal(longitude);
        var lat = new BigDecimal(latitude);
        if (lon.signum() <= 0 || lat.signum() <= 0 || lon.compareTo(BigDecimal.valueOf(180)) > 0 || lat.compareTo(BigDecimal.valueOf(90)) > 0) return FAILED;
        // 保留来源以区分天地图和高德坐标，页面仅显示原型规定的 GEO-经度,纬度。
        String code = "GEO-" + lon.setScale(4, RoundingMode.HALF_UP).toPlainString() + ","
                + lat.setScale(4, RoundingMode.HALF_UP).toPlainString() + "@" + provider;
        return new Result(code, "");
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
