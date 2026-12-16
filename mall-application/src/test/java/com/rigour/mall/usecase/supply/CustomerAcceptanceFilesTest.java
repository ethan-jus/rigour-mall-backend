package com.rigour.mall.usecase.supply;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.supply.api.EvidenceStore;
import com.rigour.mall.supply.api.WarehouseFulfillment.ProofTarget;
import com.rigour.mall.supply.api.WarehouseFulfillment.Receipt;
import com.rigour.mall.supply.api.WarehouseFulfillment.ReceiptResult;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CustomerAcceptanceFilesTest {
    private final FileStorage storage = mock(FileStorage.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final TransactionStatus status = mock(TransactionStatus.class);
    private final ProofTarget target = new ProofTarget(11, false);
    private final List<String> keys = List.of("photo");
    private final Receipt receipt = new Receipt("QS1", "PS1", Instant.now(), keys, List.of());
    private final CustomerAcceptanceFiles files;

    CustomerAcceptanceFilesTest() {
        var evidence = mock(EvidenceStore.class);
        when(evidence.read(9, "photo", Set.of(), Set.of(), Set.of()))
                .thenReturn(new EvidenceStore.Photo("image/png", new byte[]{1}));
        when(storage.upload(any(), any())).thenReturn(new FileStorage.Metadata(72, FileStorage.Bucket.PRIVATE,
                "dev/acceptance/72.png", "凭证.png", "image/png", 1, "digest", FileStorage.Uploader.STAFF, 9, Instant.now()));
        when(manager.getTransaction(any())).thenReturn(status);
        files = new CustomerAcceptanceFiles(evidence, storage, manager);
    }

    @Test
    void ambiguousCommitDoesNotDiscardProofThatTradeMayAlreadyReference() {
        doThrow(new DataAccessResourceFailureException("提交结果未知")).when(manager).commit(status);
        assertThatThrownBy(() -> files.submit(target, 9, keys, objects -> new ReceiptResult(receipt, false)))
                .isInstanceOf(DataAccessResourceFailureException.class);
        verify(storage, never()).deleteAll(any(), any());
    }

    @Test
    void failedWriteCleansOnlyThisAttemptsUpload() {
        assertThatThrownBy(() -> files.submit(target, 9, keys, objects -> {
            throw BizException.stateConflict("交易拒绝");
        })).isInstanceOf(BizException.class);
        verify(manager).rollback(status);
        verify(storage).deleteAll(new FileStorage.Owner("acceptance", 11), List.of(72L));
    }

    @Test
    void racingReplayDiscardsOnlyTheRedundantUpload() {
        files.submit(target, 9, keys, objects -> new ReceiptResult(receipt, true));
        verify(storage).deleteAll(new FileStorage.Owner("acceptance", 11), List.of(72L));
    }
}
