package com.rigour.mall.usecase.media;

import static com.rigour.mall.usecase.media.SupplierCertificateFiles.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.identity.api.StaffPlatform.Access;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.SupplierDirectory.CertInput;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SupplierCertificateFilesTest {
    private final FileStorage files = mock(FileStorage.class);
    private final CertificateLinkMapper links = mock(CertificateLinkMapper.class);
    private final SupplierCertificateFiles service = new SupplierCertificateFiles(files, links);
    private final List<CertInput> certs = List.of(new CertInput(null, "LICENSE", "证照", null, "file:7", null));

    private Actor actor(long id) {
        return new Actor(new Access(id, "staff", "员工", 1L, false, List.of(), Set.of(), Set.of(), Map.of()),
                "127.0.0.1");
    }

    @Test
    void onlyUploaderCanPreviewOrBindPendingFile() {
        when(files.metadata(OWNER, 7L)).thenReturn(new FileStorage.Metadata(7L, FileStorage.Bucket.PRIVATE,
                "cert", "a.pdf", "application/pdf", 123, "digest", FileStorage.Uploader.STAFF, 10L, Instant.EPOCH));
        assertThatThrownBy(() -> service.preview(actor(12), 7L)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.checkNewFiles(actor(12), certs, List.of())).isInstanceOf(BizException.class);
        verify(files, never()).downloadUrl(OWNER, 7L);

        when(files.downloadUrl(OWNER, 7L)).thenReturn("signed");
        service.checkNewFiles(actor(10), certs, List.of());
        assertThat(service.preview(actor(10), 7L)).isEqualTo("signed");
    }

    @Test
    void supplierReadersCanViewAnAttachedFile() {
        when(links.attached("file:7")).thenReturn(true);
        when(files.downloadUrl(OWNER, 7L)).thenReturn("signed");
        assertThat(service.preview(actor(12), 7L)).isEqualTo("signed");
    }
}
