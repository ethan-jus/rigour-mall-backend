package com.rigour.mall.integration.cos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.FileStorage.Bucket;
import com.rigour.mall.foundation.FileStorage.Owner;
import com.rigour.mall.foundation.FileStorage.Upload;
import com.rigour.mall.foundation.FileStorage.Uploader;
import com.rigour.mall.foundation.IdGenerator;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class CosFileStorageTest {
    private static final Owner OWNER = new Owner("trade", 11);
    private static final byte[] CONTENT = {1, 2, 3};
    private final HttpClient http = mock(HttpClient.class);
    private final FileObjectMapper mapper = mock(FileObjectMapper.class);
    private final List<HttpRequest> requests = new ArrayList<>();
    private final CosFileStorage files = new CosFileStorage(new CosRestObjectStorage(new CosProperties(
            new CosBucketProperties(true, "public-1234567890", "ap-beijing", "public-id", "mock-public",
                    null, "dev/catalog/listings", "https://media.example.test"),
            new CosBucketProperties(true, "private-1234567890", "ap-beijing", "private-id", "mock-private",
                    "private-token", "dev/mall/private", null), "dev/public", false),
            http, Clock.systemUTC()), mapper, new IdGenerator(2));

    @ParameterizedTest
    @EnumSource(Bucket.class)
    void usesCorrectBucketAndSignsTransfersWithoutExposingCredentials(Bucket bucket) throws Exception {
        respond(200, 200, 204);
        boolean open = bucket == Bucket.PUBLIC;
        var owner = open ? new Owner("help", 1) : OWNER;
        when(mapper.insert(eq(owner), any())).thenReturn(1);
        var upload = open ? new Upload(bucket, owner, Uploader.STAFF, 1, "帮助.pdf", "application/pdf", CONTENT.length)
                : upload(bucket);
        var info = files.upload(upload, new ByteArrayInputStream(CONTENT));
        String host = (open ? "public" : "private") + "-1234567890.cos.ap-beijing.myqcloud.com";
        assertThat(info.objectKey()).startsWith(open ? "dev/public/help/" : "dev/mall/private/trade/")
                .endsWith(".pdf").doesNotContain("合同");
        when(mapper.find(owner, List.of(info.id()))).thenReturn(List.of(row(info.id(), info.objectKey())));
        String url = files.downloadUrl(owner, info.id());
        if (open) {
            assertThat(url).isEqualTo("https://media.example.test/" + info.objectKey());
        } else {
            assertThat(url).startsWith("https://" + host + "/" + info.objectKey() + "?")
                    .contains("q-signature=", "x-cos-security-token=private-token").doesNotContain("mock-private");
        }
        var destination = new ByteArrayOutputStream();
        files.download(owner, info.id(), destination);
        assertThat(destination.toByteArray()).isEqualTo(CONTENT);
        files.delete(owner, info.id());
        verify(mapper).markDeleted(owner, info.id());
        assertThat(requests).extracting(HttpRequest::method).containsExactly("PUT", "GET", "DELETE");
        for (var request : requests) {
            assertThat(request.uri().getHost()).isEqualTo(host);
            assertThat(request.uri().getPath()).isEqualTo("/" + info.objectKey());
            assertThat(request.headers().firstValue("Authorization").orElseThrow())
                    .contains(open ? "q-ak=public-id" : "q-ak=private-id");
        }
        assertThat(requests.getFirst().headers().firstValue("Content-Disposition")).contains("attachment");
    }

    @Test
    void compensatesOnlyTheGeneratedObjectWhenPersistenceFails() throws Exception {
        respond(200, 204);
        when(mapper.insert(eq(OWNER), any())).thenThrow(new DataAccessResourceFailureException("test"));
        assertThatThrownBy(() -> files.upload(upload(Bucket.PRIVATE), new ByteArrayInputStream(CONTENT)))
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(requests).extracting(HttpRequest::method).containsExactly("PUT", "DELETE");
        assertThat(requests.getLast().uri()).isEqualTo(requests.getFirst().uri());
    }

    @Test
    void publicLookupRequiresMatchingModuleBusinessIdAndPublicKey() {
        var owner = new Owner("promo_2027", 1);
        var privateOwner = new Owner(owner.domain(), 2);
        var other = new Owner(owner.domain(), 3);
        String name = "12345678-1111-4111-8111-123456789012.png";
        when(mapper.references(eq(owner.domain()), any())).thenReturn(List.of(
                reference(1, 10, "dev/public/promo_2027/" + name),
                reference(2, 20, "dev/mall/private/promo_2027/" + name),
                reference(3, 30, "dev/public/banner/" + name),
                reference(4, 40, "dev/public/promo_2027/" + name)));
        var result = files.publicFiles(owner.domain(), Map.of(owner, 10L, privateOwner, 20L, other, 30L,
                new Owner(owner.domain(), 5), 40L));
        assertThat(result).containsOnlyKeys(owner);
        assertThat(result.get(owner).url()).isEqualTo("https://media.example.test/dev/public/promo_2027/" + name);
        assertThatThrownBy(() -> files.publicFiles("../banner", Map.of(owner, 10L))).isInstanceOf(BizException.class);
        verifyNoInteractions(http);
    }

    private FileObjectMapper.Reference reference(long businessId, long id, String key) {
        return new FileObjectMapper.Reference(businessId, id, key, "海报.png", "image/png", CONTENT.length,
                "digest", Uploader.STAFF, 1L, Instant.now());
    }

    @Test
    void reportsOnlyFailedDeletesAndTreatsMissingObjectsAsDeleted() throws Exception {
        respond(503, 404);
        when(mapper.find(OWNER, Set.of(1L, 2L))).thenReturn(List.of(
                row(1, "dev/public/trade/12345678-1111-4111-8111-123456789012.pdf"),
                row(2, "dev/mall/private/trade/12345678-1111-4111-8111-123456789013.pdf")));
        assertThat(files.deleteAll(OWNER, List.of(1L, 2L, 2L))).containsExactly(1L);
        verify(mapper, never()).markDeleted(OWNER, 1);
        verify(mapper).markDeleted(OWNER, 2);
        assertThat(requests).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod/public/trade/", "dev/public/trade/../", "dev/public/finance/",
            "dev/catalog/listings/", "prod/mall/private/trade/"})
    void rejectsKeysOutsideTheBusinessDirectory(String directory) {
        when(mapper.find(OWNER, List.of(1L))).thenReturn(List.of(
                row(1, directory + "12345678-1111-4111-8111-123456789012.pdf")));
        assertThatThrownBy(() -> files.delete(OWNER, 1)).isInstanceOf(BizException.class);
        verifyNoInteractions(http);
    }

    @Test
    void doesNotForwardCosErrorBodiesToTheCaller() throws Exception {
        respond(403);
        when(mapper.find(OWNER, List.of(1L))).thenReturn(List.of(
                row(1, "dev/public/trade/12345678-1111-4111-8111-123456789012.pdf")));
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> files.download(OWNER, 1, output)).isInstanceOfSatisfying(BizException.class,
                ex -> assertThat(ex.errorCode()).isEqualTo(ErrorCode.OBJECT_STORAGE_UPSTREAM_FAILURE));
        assertThat(output.size()).isZero();
    }

    @Test
    void rejectsUnsafeNamesAndTransferInsideAnOpenTransaction() {
        assertThatThrownBy(() -> new Owner("../finance", 1)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> new Upload(Bucket.PUBLIC, OWNER, Uploader.STAFF, 1, "../a", "text/plain", 1))
                .isInstanceOf(BizException.class);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertThatThrownBy(() -> files.delete(OWNER, 1)).isInstanceOf(IllegalStateException.class);
            verifyNoInteractions(mapper, http);
        } finally {
            TransactionSynchronizationManager.clear();
        }
    }

    private Upload upload(Bucket bucket) {
        return new Upload(bucket, OWNER, Uploader.STAFF, 1, "合同.PDF", "application/pdf", CONTENT.length);
    }

    private FileObjectMapper.Row row(long id, String key) {
        return new FileObjectMapper.Row(id, key, "合同.PDF", "application/pdf", CONTENT.length, "digest",
                Uploader.STAFF, 1L, Instant.now(), false);
    }

    @SuppressWarnings("unchecked")
    private void respond(int... statuses) throws Exception {
        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenAnswer(call -> {
            HttpRequest request = call.getArgument(0);
            int status = statuses[requests.size()];
            requests.add(request);
            var response = mock(HttpResponse.class);
            when(response.statusCode()).thenReturn(status);
            when(response.body()).thenReturn(new ByteArrayInputStream(CONTENT));
            return response;
        });
    }
}
