package com.rigour.mall.usecase.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.customer.api.CheckoutCustomerReads;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.FileStorage.Bucket;
import com.rigour.mall.foundation.FileStorage.Metadata;
import com.rigour.mall.foundation.FileStorage.Owner;
import com.rigour.mall.foundation.FileStorage.Uploader;
import com.rigour.mall.identity.api.MemberProfiles;
import com.rigour.mall.identity.api.MemberProfiles.Profile;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.SimpleTransactionStatus;

class MiniProfilesTest {
    private final MemberProfiles profiles = mock(MemberProfiles.class);
    private final FileStorage files = mock(FileStorage.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final MiniProfiles service = new MiniProfiles(profiles, mock(CheckoutCustomerReads.class), files, manager);
    private final Owner owner = new Owner("member-avatar", 18);
    private final Profile current = new Profile(18, "小林", null, null, "简介", null, null, null, null, null, null, "old");

    @Test
    void onlyRetiresTheReplacedFileAndUsesTheMembersPrivateUrl() {
        var image = prepare();
        assertThat(service.replaceAvatar(18, image)).isEqualTo("temporary");
        verify(profiles).save(18, current.withAvatar("new"));
        verify(files).delete(owner, 1);
        verify(files, never()).delete(owner, 2);
        when(profiles.get(18, false)).thenReturn(current.withAvatar("new"));
        assertThat(service.get(18).avatarUrl()).isEqualTo("temporary");
    }

    @Test
    void rollbackDiscardsNewUploadOnly() {
        var image = prepare();
        doThrow(BizException.stateConflict("保存失败")).when(profiles).save(18, current.withAvatar("new"));
        assertThatThrownBy(() -> service.replaceAvatar(18, image)).isInstanceOf(BizException.class);
        verify(files).delete(owner, 2);
        verify(files, never()).delete(owner, 1);
    }

    @Test
    void uncertainCommitKeepsBothObjects() {
        var image = prepare();
        doThrow(new TransactionSystemException("提交结果未知")).when(manager).commit(any());
        assertThatThrownBy(() -> service.replaceAvatar(18, image)).isInstanceOf(TransactionSystemException.class);
        verify(files, never()).delete(owner, 1);
        verify(files, never()).delete(owner, 2);
    }

    @Test
    void lostCommitAcknowledgementKeepsBothObjects() {
        var image = prepare();
        doThrow(new DataAccessResourceFailureException("提交时连接中断")).when(manager).commit(any());
        assertThatThrownBy(() -> service.replaceAvatar(18, image)).isInstanceOf(DataAccessResourceFailureException.class);
        verify(files, never()).delete(owner, 1);
        verify(files, never()).delete(owner, 2);
    }

    @Test
    void rejectsDisguisedContentBeforeUpload() {
        var fake = new MockMultipartFile("file", "fake.jpg", "image/jpeg", new byte[]{1, 2, 3});
        assertThatThrownBy(() -> service.replaceAvatar(18, fake)).isInstanceOf(BizException.class);
        verifyNoInteractions(files, profiles);
    }

    private MockMultipartFile prepare() {
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(profiles.get(18, true)).thenReturn(current);
        var old = metadata(1, "old");
        var uploaded = metadata(2, "new");
        when(files.list(owner)).thenReturn(List.of(old, uploaded));
        var upload = new FileStorage.Upload(Bucket.PRIVATE, owner, Uploader.CUSTOMER, 18, "avatar.jpg", "image/jpeg", 5);
        when(files.upload(org.mockito.ArgumentMatchers.eq(upload), any())).thenReturn(uploaded);
        when(files.downloadUrl(owner, 2)).thenReturn("temporary");
        return new MockMultipartFile("file", "input.jpg", "image/jpeg", new byte[]{-1, -40, -1, -1, -39});
    }

    private Metadata metadata(long id, String key) {
        return new Metadata(id, Bucket.PRIVATE, key, "avatar.jpg", "image/jpeg", 5, "hash",
                Uploader.CUSTOMER, 18, Instant.EPOCH);
    }
}
