package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.ListingCatalog;
import com.rigour.mall.catalog.api.enums.ListingDuplicateStrategy;
import com.rigour.mall.catalog.api.enums.ListingImportMode;
import com.rigour.mall.catalog.api.enums.ListingImportRowAction;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;

/** 处理后台下载在售商品模板及同步导入。 */
@Service
public final class ListingImports {
    private final ListingWorkbook workbook;
    private final ManageListings management;
    private final ListingCatalog catalog;
    private final StaffPlatform staff;
    private final ObjectMapper json;
    private final TransactionTemplate transactions;

    public ListingImports(ListingWorkbook workbook, ManageListings management, ListingCatalog catalog,
                          StaffPlatform staff, ObjectMapper json,
                          PlatformTransactionManager transactionManager) {
        this.workbook = workbook;
        this.management = management;
        this.catalog = catalog;
        this.staff = staff;
        this.json = json;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public byte[] template(Actor actor) {
        management.requireImport(actor, ListingImportMode.CREATE_ONLY, ListingDuplicateStrategy.SKIP);
        return workbook.template();
    }

    public ListingImportOutcome submit(Actor actor, MultipartFile file, ListingImportMode mode,
                                       ListingDuplicateStrategy strategy, String requestKey) {
        management.requireImport(actor, mode, strategy);
        byte[] data = readFile(file);
        String filename = Objects.toString(file.getOriginalFilename(), "").toLowerCase(Locale.ROOT);
        List<ListingWorkbookRow> rows;
        try {
            rows = workbook.read(filename, data);
        } catch (BizException invalid) {
            if (invalid.errorCode() != ErrorCode.INVALID_PARAMETER) throw invalid;
            throw BizException.badRequest("file", invalid.getMessage());
        }
        String requestHash = digest(data, mode, strategy);

        return transactions.execute(transaction -> {
            long staffId = actor.access().id();
            String replay = catalog.reserveImport(staffId, requestKey, requestHash);
            if (replay != null) {
                return json.readValue(replay, ListingImportOutcome.class);
            }
            ListingImportOutcome result = apply(actor, rows, mode, strategy);
            catalog.completeImport(staffId, requestKey, json.writeValueAsString(result));
            staff.record(actor, "在售商品", "导入在售商品",
                    "新增 %d 行，更新 %d 行，跳过 %d 行，失败 %d 行".formatted(
                            result.createdCount(), result.updatedCount(), result.skippedCount(), result.failedCount()),
                    true);
            return result;
        });
    }

    private ListingImportOutcome apply(Actor actor, List<ListingWorkbookRow> rows,
                                       ListingImportMode mode, ListingDuplicateStrategy strategy) {
        long staffId = actor.access().id();
        var actions = management.actions(actor);
        boolean overwrite = mode == ListingImportMode.CREATE_OR_UPDATE && strategy == ListingDuplicateStrategy.OVERWRITE;
        var errors = new ArrayList<ListingImportRowError>();
        // 按统一 SKU 次序写入，降低跨文件同时覆盖相同货架时的交叉加锁。
        var candidates = new TreeMap<String, ListingWorkbookRow>(String.CASE_INSENSITIVE_ORDER);
        List<String> references = rows.stream().map(ListingWorkbookRow::productReference)
                .filter(Objects::nonNull).distinct().toList();
        var resolved = catalog.resolveImportSkus(references);
        int skipped = 0;
        for (ListingWorkbookRow row : rows) {
            if (row.error() != null) {
                errors.add(new ListingImportRowError(row.rowNumber(), row.error()));
                continue;
            }
            String sku;
            if (row.draft() != null) {
                sku = row.draft().skuCode();
            } else {
                var match = resolved.get(row.productReference());
                if (match == null || match.ambiguous()) {
                    String reason = match == null ? "未匹配到启用的商品，请在商品名称列填写准确名称或 SKU 编码"
                            : "商品名称对应多个启用规格，请在商品名称列填写准确 SKU 编码";
                    errors.add(new ListingImportRowError(row.rowNumber(), reason));
                    continue;
                }
                if (match.saleProductNo() != null && !overwrite) {
                    skipped++;
                    continue;
                }
                // 先剔除无法创建的行，避免同文件里的错误发布请求挤掉该 SKU 的有效草稿。
                if (match.saleProductNo() == null && row.patch().targetStatus(ListingStatus.PENDING) != ListingStatus.PENDING) {
                    errors.add(new ListingImportRowError(row.rowNumber(), "新增货架只能待发布，导入后补齐图片和描述再发布"));
                    continue;
                }
                sku = match.skuCode();
            }
            var repeated = strategy == ListingDuplicateStrategy.OVERWRITE
                    ? candidates.put(sku, row)
                    : candidates.putIfAbsent(sku, row);
            if (repeated != null) {
                skipped++;
            }
        }

        var counters = new EnumMap<ListingImportRowAction, Integer>(ListingImportRowAction.class);
        int numberCount = (int) candidates.values().stream()
                .filter(row -> row.draft() != null || resolved.get(row.productReference()).saleProductNo() == null)
                .count();
        long listingNumber = numberCount == 0 ? 0 : catalog.reserveImportNumbers(staffId, numberCount);
        for (var entry : candidates.entrySet()) {
            ListingWorkbookRow row = entry.getValue();
            try {
                ListingImportRowAction action;
                if (row.draft() == null) {
                    action = catalog.importPrototypeRow(staffId, resolved.get(row.productReference()), row.patch(),
                            actions, listingNumber);
                } else {
                    row.draft().imageFileKeys().forEach(management::verifyImage);
                    action = catalog.importRow(staffId, row.draft(), mode, strategy, actions.changeStatus(), listingNumber);
                }
                if (action == ListingImportRowAction.CREATED) {
                    listingNumber++;
                }
                counters.merge(action, 1, Integer::sum);
            } catch (BizException invalidRow) {
                errors.add(new ListingImportRowError(row.rowNumber(), invalidRow.getMessage()));
            }
        }
        errors.sort(Comparator.comparingInt(ListingImportRowError::rowNumber));
        return new ListingImportOutcome(counters.getOrDefault(ListingImportRowAction.CREATED, 0),
                counters.getOrDefault(ListingImportRowAction.UPDATED, 0),
                counters.getOrDefault(ListingImportRowAction.SKIPPED, 0) + skipped, errors.size(),
                List.copyOf(errors));
    }

    private static byte[] readFile(MultipartFile file) {
        if (file.isEmpty()) {
            throw BizException.badRequest("file", "请上传在售商品 XLSX、XLS 或 CSV 导入文件");
        }
        if (file.getSize() > ListingWorkbook.MAX_FILE_BYTES) {
            throw new BizException.InvalidField(ErrorCode.PAYLOAD_TOO_LARGE, "file", "导入文件不能超过 8 MiB，请拆分后再上传");
        }
        try (var input = file.getInputStream()) {
            byte[] data = input.readNBytes(ListingWorkbook.MAX_FILE_BYTES + 1);
            if (data.length > ListingWorkbook.MAX_FILE_BYTES) {
                throw new BizException.InvalidField(ErrorCode.PAYLOAD_TOO_LARGE, "file", "导入文件不能超过 8 MiB，请拆分后再上传");
            }
            return data;
        } catch (IOException unreadable) {
            throw BizException.badRequest("file", "无法读取在售商品导入文件，请重新选择文件");
        }
    }

    private static String digest(byte[] bytes, ListingImportMode mode, ListingDuplicateStrategy strategy) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update((mode.name() + ":" + strategy.name() + ":").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
