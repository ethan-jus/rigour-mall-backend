package com.rigour.mall.usecase.masterdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.tabular.ImportColumns.Row;
import com.rigour.mall.identity.api.StaffPlatform;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

class WorkbookImportsTest {
    private final ImportJobMapper jobs = mock(ImportJobMapper.class);
    private final StaffPlatform staff = mock(StaffPlatform.class);
    private final WorkbookImports imports = new WorkbookImports(staff, jobs, new IdGenerator(8));
    private final StaffPlatform.Actor actor = new StaffPlatform.Actor(
            new StaffPlatform.Access(7, "test", "测试", 1, false, List.of(), Set.of(), Set.of(), Map.of()), "");
    private final List<Row> rows = List.of(new Row(2, Map.of()), new Row(6, Map.of()));

    @Test
    void onlyTheFirstSubmissionCanReachBusinessWrites() {
        var saved = new ArrayList<Row>();
        when(jobs.insert(anyLong(), startsWith("WB"), eq("CLUB"), startsWith("sha256:"), eq(2), eq(7L)))
                .thenReturn(1).thenThrow(new DuplicateKeyException("job_no"));
        var file = new byte[]{1, 2, 3};
        assertThat(imports.save(actor, "CLUB", file, rows, saved::add)).isEqualTo(2);
        assertThatThrownBy(() -> imports.save(actor, "CLUB", file, rows, saved::add))
                .isInstanceOfSatisfying(BizException.class, ex -> assertThat(ex.httpStatus()).isEqualTo(409));
        assertThat(saved).containsExactlyElementsOf(rows);
    }

    @Test
    void failureKeepsOriginalRowNumberAndDoesNotRecordSuccess() {
        when(jobs.insert(anyLong(), startsWith("WB"), eq("CLUB"), startsWith("sha256:"), eq(2), eq(7L)))
                .thenReturn(1);
        assertThatThrownBy(() -> imports.save(actor, "CLUB", new byte[]{1}, rows, row -> {
            if (row.number() == 6) {
                throw BizException.duplicate("俱乐部编码已存在");
            }
        })).isInstanceOfSatisfying(BizException.class, ex -> assertThat(ex.httpStatus()).isEqualTo(409))
                .hasMessageContaining("第 6 行，俱乐部编码已存在");
        verifyNoInteractions(staff);
    }
}
