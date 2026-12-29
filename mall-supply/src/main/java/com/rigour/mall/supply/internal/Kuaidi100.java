package com.rigour.mall.supply.internal;

import com.rigour.mall.supply.api.Logistics.Node;
import com.rigour.mall.supply.internal.TrackingMapper.Bill;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static java.nio.charset.StandardCharsets.UTF_8;

@Component
class Kuaidi100 {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");
    private static final String MOBILE = "(?<![0-9])1[3-9][0-9][ -]?[0-9]{4}[ -]?[0-9]{4}(?![0-9])";
    // 无结构化身份字段。姓名仅匹配常见姓氏开头的短姓名，陌生表述保守遮蔽。
    private static final String COURIER_NAME =
            "[王李张刘陈杨黄赵吴周徐孙马朱胡郭何林罗高郑梁谢宋唐许韩冯邓曹彭曾肖田董潘袁蔡蒋余杜叶程苏魏吕丁任"
                    + "沈姚卢姜崔钟谭陆汪范金石廖贾夏韦傅方白邹孟熊秦邱侯江尹薛闫段雷龙史陶黎贺顾毛郝龚邵万钱严赖]"
                    + "(?!联系|致电|回拨|通知|拨打|呼叫|转交|送达)[\\p{IsHan}]{1,2}";
    private static final String SERVICE_ROLE = "(?:快递员|派件员|派送员|配送员|揽件员|揽收员|揽收人|取件员|客服)";
    private static final String PHONE_LABEL = "(?:联系号码|联系电话|电话|手机|热线)";
    private static final String BRACKETED = "[（(【]" + MOBILE + "[）)】]";
    private static final String NAMED_CONTACT = COURIER_NAME + "(?: *" + BRACKETED
            + "|(?: +|[，, ]*" + PHONE_LABEL + "[：: ]*)" + MOBILE + ")";
    // 逐个号码判断归属。相邻的客户电话不能借用同一节点中较早的快递员标记。
    private static final Pattern CONTACT = Pattern.compile(
            "(" + SERVICE_ROLE + "(?:" + PHONE_LABEL + ")?[：: ]*(?:"
                    + MOBILE + "|" + BRACKETED + "|" + NAMED_CONTACT + ")"
                    + "|】的" + COURIER_NAME + " *" + BRACKETED + "(?= *正在为您(?:派件|派送|配送)))"
                    + "|" + MOBILE);
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final ObjectMapper json;
    private final String key;
    private final String customer;
    private final String callback;
    private final String secret;
    final boolean enabled;

    Kuaidi100(ObjectMapper json, @Value("${mall.kuaidi100.enabled:false}") boolean enabled,
              @Value("${mall.kuaidi100.key:}") String key, @Value("${mall.kuaidi100.customer:}") String customer,
              @Value("${mall.kuaidi100.callback:}") String callback, @Value("${mall.kuaidi100.secret:}") String secret) {
        this.json = json;
        this.enabled = enabled;
        this.key = key;
        this.customer = customer;
        this.callback = callback;
        this.secret = secret;
        if (enabled && (key.isBlank() || customer.isBlank() || secret.length() < 32
                || !callback.matches("https://[^/?#]+/api/callback/v1/kuaidi100/tracking"))) {
            throw new IllegalStateException("启用快递100须提供授权信息、回调密钥和公网 HTTPS 回调地址");
        }
    }

    static String code(String carrier) {
        return switch (carrier == null ? "" : carrier.strip()) {
            case "顺丰", "顺丰速运", "顺丰快递", "SF" -> "shunfeng";
            case "京东", "京东物流", "京东快递" -> "jd";
            case "中通", "中通快递" -> "zhongtong";
            case "圆通", "圆通速递", "圆通快递" -> "yuantong";
            case "申通", "申通快递" -> "shentong";
            case "韵达", "韵达快递" -> "yunda";
            case "德邦快递" -> "debangkuaidi";
            case "EMS", "邮政EMS" -> "ems";
            default -> "";
        };
    }

    private static String digest(String algorithm, String input) {
        try {
            return HexFormat.of().withUpperCase().formatHex(
                    MessageDigest.getInstance(algorithm).digest(input.getBytes(UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private String salt(long id) {
        return digest("SHA-256", id + ":" + secret).substring(0, 32);
    }

    boolean valid(long id, String param, String sign) {
        return enabled && param != null && param.length() <= 512000 && sign != null
                && MessageDigest.isEqual(digest("MD5", param + salt(id)).getBytes(UTF_8), sign.getBytes(UTF_8));
    }

    JsonNode post(String path, Map<String, String> fields) throws IOException, InterruptedException {
        String body = fields.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), UTF_8))
                .collect(Collectors.joining("&"));
        var request = HttpRequest.newBuilder(URI.create("https://poll.kuaidi100.com/poll" + path))
                .timeout(Duration.ofSeconds(6))
                .header("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString(UTF_8));
        if (response.statusCode() != 200) {
            throw new IOException("快递100请求失败");
        }
        return json.readTree(response.body());
    }

    boolean subscribe(Bill bill) throws IOException, InterruptedException {
        var options = new LinkedHashMap<String, String>();
        options.put("callbackurl", callback + "?id=" + bill.id());
        options.put("salt", salt(bill.id()));
        if (bill.phoneTail() != null) {
            options.put("phone", bill.phoneTail());
        }
        String param = json.writeValueAsString(Map.of("company", bill.carrierCode(), "number", bill.trackingNo(),
                "key", key, "parameters", options));
        var reply = post("", Map.of("schema", "json", "param", param));
        checkPhone(bill, reply);
        String code = reply.path("returnCode").asString("");
        return "200".equals(code) || "501".equals(code);
    }

    static class PhoneMismatch extends IllegalArgumentException {}

    static void checkPhone(Bill bill, JsonNode reply) {
        if (("shunfeng".equals(bill.carrierCode()) || "zhongtong".equals(bill.carrierCode()))
                && "408".equals(reply.path("returnCode").asString(""))
                && reply.path("message").asString("").contains("验证码错误")) {
            throw new PhoneMismatch();
        }
    }

    JsonNode query(Bill bill, String tail) throws IOException, InterruptedException {
        var data = new LinkedHashMap<String, String>();
        data.put("com", bill.carrierCode());
        data.put("num", bill.trackingNo());
        if (tail != null) {
            data.put("phone", tail);
        }
        String param = json.writeValueAsString(data);
        return post("/query.do", Map.of("customer", customer, "param", param,
                "sign", digest("MD5", param + key + customer)));
    }

    record Snapshot(String state, LocalDateTime latest, List<Node> nodes) {}

    static Snapshot parse(Bill bill, JsonNode result) {
        if (!bill.carrierCode().equals(result.path("com").asString(""))
                || !bill.trackingNo().equalsIgnoreCase(result.path("nu").asString(""))
                || !"200".equals(result.path("status").asString("")) || !result.path("data").isArray()) {
            throw new IllegalArgumentException("物流单据不匹配或查询失败");
        }
        var nodes = new ArrayList<Node>();
        for (var row : result.path("data")) {
            String time = row.path("ftime").asString(row.path("time").asString(""));
            String text = CONTACT.matcher(row.path("context").asString(""))
                    .replaceAll(match -> {
                        String value = match.group();
                        if (match.group(1) != null) {
                            return value;
                        }
                        return value.substring(0, 3) + "****" + value.substring(value.length() - 4);
                    });
            if (!text.isBlank() && !time.isBlank()) {
                var instant = LocalDateTime.parse(time, TIME).toInstant(ZoneOffset.ofHours(8));
                nodes.add(new Node(instant.toString(), text));
            }
        }
        if (nodes.isEmpty()) {
            throw new IllegalArgumentException("未返回物流节点");
        }
        nodes.sort(java.util.Comparator.comparing(Node::time).reversed());
        var latest = LocalDateTime.ofInstant(java.time.Instant.parse(nodes.getFirst().time()), ZoneOffset.UTC);
        String state = switch (result.path("state").asString("")) {
            case "0" -> "IN_TRANSIT";
            case "1" -> "COLLECTED";
            case "2", "13" -> "EXCEPTION";
            case "3" -> "SIGNED";
            case "4" -> "RETURNED";
            case "5" -> "OUT_FOR_DELIVERY";
            case "6" -> "RETURNING";
            case "7" -> "TRANSFERRED";
            case "8" -> "CUSTOMS";
            case "10", "11" -> "CLEARING";
            case "12" -> "CLEARED";
            case "14" -> "REJECTED";
            default -> "UNKNOWN";
        };
        return new Snapshot(state, latest, List.copyOf(nodes));
    }
}
