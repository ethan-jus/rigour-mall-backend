package com.rigour.mall.usecase.masterdata;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.foundation.tabular.ImportColumns.Row;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Consumer;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkbookImports {
    private final StaffPlatform staff;
    private final ImportJobMapper jobs;
    private final IdGenerator ids;

    WorkbookImports(StaffPlatform staff, ImportJobMapper jobs, IdGenerator ids) {
        this.staff = staff;
        this.jobs = jobs;
        this.ids = ids;
    }

    /** 文件先在事务外解析。相同业务、相同文件共享任务号，唯一约束阻止并发重放。 */
    @Transactional
    public int save(Actor actor, String type, byte[] file, List<Row> rows, Consumer<Row> create) {
        String digest = digest(file);
        // job_no 固定 32 位，业务类型最长 48 位，计入摘要而不占用前缀长度。
        String number = "WB" + digest((type + ":" + digest).getBytes(StandardCharsets.UTF_8)).substring(0, 30);
        try {
            // 仅留内容指纹，不存含个人资料的原件。任务与所有新增行同时提交，失败后可重试。
            if (jobs.insert(ids.nextId(), number, type, "sha256:" + digest, rows.size(), actor.access().id()) != 1) {
                throw BizException.stateConflict("未能登记导入任务");
            }
        } catch (DuplicateKeyException duplicate) {
            throw BizException.duplicate("该文件已导入，请勿重复提交");
        }
        for (Row row : rows) {
            try {
                create.accept(row);
            } catch (BizException ex) {
                throw new BizException(ex.errorCode(), "第 " + row.number() + " 行，" + ex.getMessage(), ex);
            } catch (DuplicateKeyException duplicate) {
                throw BizException.duplicate("第 " + row.number() + " 行，业务编码已存在");
            }
        }
        staff.record(actor, "主档管理", "批量新增", type + " · " + rows.size() + " 条", true);
        return rows.size();
    }

    private static String digest(byte[] file) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
