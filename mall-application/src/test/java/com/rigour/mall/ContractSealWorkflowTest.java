package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.FileStorage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** 仅替换文件存储，实际走鉴权、HTTP、模板版本、JSON 存储与冲突补偿。 */
class ContractSealWorkflowTest extends AdminHttpTestSupport {
    private static final String TEMPLATE = "contract/templates/CT-15";
    private static final String VERSIONS = TEMPLATE + "/versions";
    private static final String KEY = "contract/2026/12/16/test.png";
    @MockitoBean FileStorage files;

    @Test
    void confirmKeepClearAndRollbackRespectTheOriginalEdition() throws Exception {
        var client = new Browser();
        var auth = client.write("POST", "auth/login", Map.of("username", "developer", "password", BOOTSTRAP), 200);
        String token = auth.get("accessToken").asString();
        client.login("developer", BOOTSTRAP, 200);
        var base = client.read(TEMPLATE);
        assertThat(base.get("readOnly").asBoolean()).isFalse();
        int version = base.get("version").asInt();
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB), "png", bytes);
        var png = bytes.toByteArray();
        var key = new java.util.concurrent.atomic.AtomicReference<>(KEY);
        when(files.upload(any(), any())).thenAnswer(call -> {
            var upload = call.getArgument(0, FileStorage.Upload.class);
            assertThat(upload.owner().domain()).isEqualTo("contract");
            assertThat(upload.bucket()).isEqualTo(FileStorage.Bucket.PRIVATE);
            return new FileStorage.Metadata(10L, upload.bucket(), key.get(), "seal.png", "image/png",
                    png.length, "digest", upload.uploader(), upload.uploaderId(), Instant.EPOCH);
        });
        var invalid = json.readTree(upload(token, version, new byte[] {1, 2, 3}, "测试合同", 400));
        assertThat(invalid.at("/errors/0/field").asString()).isEqualTo("file");
        assertThat(invalid.get("code").asString()).isEqualTo("INVALID_IMAGE");
        assertThat(invalid.get("detail").asString()).contains("PNG").doesNotContain("JPEG", "WebP");
        upload(token, version, png, "{{未定义变量}}", 400);
        verify(files).delete(any(), eq(10L));
        assertThat(client.read(TEMPLATE)).isEqualTo(base);
        upload(token, version, png, "订单 {{订单编号}}", 200);
        var candidate = client.read(TEMPLATE).get("candidate");
        assertThat(candidate.get("sellerName").asString()).isEqualTo("Supplier A");
        assertThat(candidate.get("sealFileKey").asString()).isEqualTo(KEY);
        String original = VERSIONS + "/" + candidate.get("versionId").asString();
        assertThat(jdbc.queryForObject("SELECT seal_image->>'$.url' FROM contract_template_version WHERE id=?",
                String.class, candidate.get("versionId").asString())).isEmpty();
        var kept = client.write("POST", VERSIONS, Map.of("version", ++version, "content", "修订"), 200);
        assertThat(kept.at("/candidate/sellerName").asString()).isEqualTo("Supplier A");
        assertThat(kept.at("/candidate/sealFileKey").asString()).isEqualTo(KEY);
        var cleared = client.write("POST", VERSIONS, Map.of("version", ++version,
                "content", "修订", "sellerName", "Supplier B", "removeSeal", true), 200);
        assertThat(cleared.at("/candidate/sellerName").asString()).isEqualTo("Supplier B");
        assertThat(cleared.at("/candidate/sealFileKey").isNull()).isTrue();
        assertThat(client.read(original).get("sealFileKey").asString()).isEqualTo(KEY);
        assertThat(client.read(original).get("confirmedAt")).isEqualTo(candidate.get("confirmedAt"));
        // 缺少确认人的历史版本不能把导入时间当作人工确认。
        jdbc.update("UPDATE contract_template_version SET created_by=0 WHERE id=?", candidate.get("versionId").asString());
        assertThat(client.read(original).path("confirmedAt").isNull()).isTrue();
        upload(token, version, png, "版本冲突", 409);
        var noSeal = publish(client, cleared);
        assertThat(noSeal.at("/active/sealFileKey").isNull()).isTrue();
        assertThat(noSeal.at("/candidate").isNull()).isTrue();
        key.set("contract/2026/12/16/replacement.png");
        upload(token, noSeal.get("version").asInt(), png, "新正文 {{账期天数}} 天", 200);
        var saved = client.read(TEMPLATE);
        assertThat(saved.at("/active/sealFileKey").isNull()).isTrue();
        assertThat(saved.at("/candidate/sealFileKey").asString()).isEqualTo(key.get());
        var changed = publish(client, saved);
        assertThat(changed.at("/active/sealFileKey").asString()).isEqualTo(key.get());
        assertThat(changed.at("/active/content").asString()).isEqualTo("新正文 {{账期天数}} 天");
        assertThat(client.read(original).get("sealFileKey").asString()).isEqualTo(KEY);
    }

    private tools.jackson.databind.JsonNode publish(Browser client, tools.jackson.databind.JsonNode saved) throws Exception {
        return client.write("POST", VERSIONS + "/" + saved.at("/candidate/versionId").asString() + "/publication",
                Map.of("version", saved.get("version").asInt()), 200);
    }

    private String upload(String token, int version, byte[] png, String content, int expected) throws Exception {
        var body = HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(
                "--seal\r\nContent-Disposition: form-data; name=\"version\"\r\n\r\n" + version
                + "\r\n--seal\r\nContent-Disposition: form-data; name=\"sellerName\"\r\n\r\nSupplier A"
                + "\r\n--seal\r\nContent-Disposition: form-data; name=\"content\"\r\n\r\n" + content
                + "\r\n--seal\r\nContent-Disposition: form-data; name=\"file\"; filename=\"seal.png\""
                + "\r\nContent-Type: image/png\r\n\r\n"),
                HttpRequest.BodyPublishers.ofByteArray(png), HttpRequest.BodyPublishers.ofString("\r\n--seal--\r\n"));
        var req = HttpRequest.newBuilder(uri(VERSIONS + "/with-seal")).header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=seal").POST(body).build();
        var result = HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as(result.body()).isEqualTo(expected);
        return result.body();
    }
}
