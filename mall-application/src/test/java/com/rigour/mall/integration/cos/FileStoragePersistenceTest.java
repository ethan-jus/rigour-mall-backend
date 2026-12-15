package com.rigour.mall.integration.cos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.rigour.mall.AdminHttpTestSupport;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.FileStorage.Bucket;
import com.rigour.mall.foundation.FileStorage.Owner;
import com.rigour.mall.foundation.FileStorage.Upload;
import com.rigour.mall.foundation.FileStorage.Uploader;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** 使用真实迁移和 Mapper，只替换 COS 网络传输。 */
@TestPropertySource(properties = {
        "mall.cos.mini-display-domains=banner",
        "mall.cos.public-file-prefix=test/public",
        "mall.cos.private-bucket.key-prefix=test/documents"
})
class FileStoragePersistenceTest extends AdminHttpTestSupport {
    @Autowired FileStorage files;
    @Autowired JdbcTemplate database;
    @MockitoSpyBean CosRestObjectStorage cos;

    @Test
    void persistsOwnerAndDigestAndRejectsMixedBatchesBeforeDeletion() {
        doAnswer(call -> {
            call.getArgument(4, InputStream.class).transferTo(OutputStream.nullOutputStream());
            return null;
        }).when(cos).putFile(any(), anyString(), anyString(), anyLong(), any());
        doNothing().when(cos).deleteFile(any(), anyString());
        var owner = new Owner("banner", 12);
        var other = new Owner("order", 13);
        var publicFile = files.upload(new Upload(Bucket.PUBLIC, owner, Uploader.STAFF, 10,
                "介绍.PNG", "image/png", 3), new ByteArrayInputStream(new byte[]{1, 2, 3}));
        var privateFile = files.upload(new Upload(Bucket.PRIVATE, other, Uploader.CUSTOMER, 21,
                "收据.pdf", "application/pdf", 1), new ByteArrayInputStream(new byte[]{4}));

        assertThat(publicFile.sha256()).isEqualTo("039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81");
        assertThat(files.list(owner)).containsExactly(publicFile);
        assertThat(files.metadata(other, privateFile.id())).isEqualTo(privateFile);
        assertThat(database.queryForObject("SELECT created_by FROM sys_file_object WHERE id = ?", Long.class,
                privateFile.id())).isNull();
        assertThatThrownBy(() -> files.metadata(new Owner("finance", 12), publicFile.id()))
                .isInstanceOf(BizException.class);
        assertThatThrownBy(() -> files.deleteAll(owner, List.of(publicFile.id(), privateFile.id())))
                .isInstanceOf(BizException.class);
        verify(cos, never()).deleteFile(any(), anyString());

        files.delete(owner, publicFile.id());
        assertThat(files.deleteAll(owner, List.of(publicFile.id(), publicFile.id()))).isEmpty();
        verify(cos, times(1)).deleteFile(eq(Bucket.PUBLIC), eq(publicFile.objectKey()));
        assertThat(files.list(owner)).isEmpty();
        assertThatThrownBy(() -> files.metadata(owner, publicFile.id())).isInstanceOf(BizException.class);
        assertThat(files.list(other)).containsExactly(privateFile);
    }
}
