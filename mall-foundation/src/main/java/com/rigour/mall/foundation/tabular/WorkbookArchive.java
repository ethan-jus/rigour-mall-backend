package com.rigour.mall.foundation.tabular;

import com.rigour.mall.foundation.BizException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class WorkbookArchive {
    private static final int MAX_ZIP_ENTRIES = 200;

    private WorkbookArchive() {}

    public static void verify(byte[] file, long maxBytes, Supplier<BizException> invalid) {
        // 工作簿字节限额与解压限额分别校验，禁止外部链接和含宏的文件部件。
        long expanded = 0;
        var entries = new HashSet<String>();
        byte[] buffer = new byte[8192];
        try (var archive = new ZipInputStream(new ByteArrayInputStream(file))) {
            for (ZipEntry entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry()) {
                String name = entry.getName();
                String lower = name.toLowerCase(Locale.ROOT);
                if (!entries.add(lower) || entries.size() > MAX_ZIP_ENTRIES || name.startsWith("/")
                        || name.contains("\\") || name.contains("../") || lower.startsWith("xl/externallinks/")
                        || lower.contains("vbaproject")) {
                    throw invalid.get();
                }
                for (int read = archive.read(buffer); read != -1; read = archive.read(buffer)) {
                    expanded += read;
                    if (expanded > maxBytes) {
                        throw invalid.get();
                    }
                }
            }
        } catch (IOException malformed) {
            throw invalid.get();
        }
        if (!entries.contains("[content_types].xml") || !entries.contains("xl/workbook.xml")) {
            throw invalid.get();
        }
    }
}
