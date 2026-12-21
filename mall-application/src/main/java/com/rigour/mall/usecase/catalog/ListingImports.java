package com.rigour.mall.usecase.catalog;

import com.rigour.mall.catalog.api.SaleError;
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
import java.util.ArrayDeque;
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
            throw invalid.reason() == null
                    ? BizException.badRequest("file", invalid.getMessage())
                    : invalid.reason().field("file", invalid.getMessage());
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
        var candidates = new TreeMap<String, ArrayDeque<ListingWorkbookRow>>(String.CASE_INSENSITIVE_ORDER);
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
                            : "匹配到多个启用规格、停用同名项或其他 SKU，请在编码前加 SKU: 后重试";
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
            // 保留备选行。状态流转、图集、权限等业务条件要到锁定货架后才能最终判断。
            var candidatesForSku = candidates.computeIfAbsent(sku, key -> new ArrayDeque<>());
            if (strategy == ListingDuplicateStrategy.OVERWRITE) {
                candidatesForSku.addFirst(row);
            } else {
                candidatesForSku.addLast(row);
            }
        }

        var counters = new EnumMap<ListingImportRowAction, Integer>(ListingImportRowAction.class);
        for (var group : candidates.values()) {
            while (!group.isEmpty()) {
                ListingWorkbookRow row = group.removeFirst();
                try {
                    ListingImportRowAction action;
                    if (row.draft() == null) {
                        action = catalog.importPrototypeRow(staffId, resolved.get(row.productReference()), row.patch(),
                                actions);
                    } else {
                        row.draft().imageFileKeys().forEach(management::verifyImage);
                        action = catalog.importRow(staffId, row.draft(), mode, strategy, actions.changeStatus());
                    }
                    counters.merge(action, 1, Integer::sum);
                    skipped += group.size();
                    break;
                } catch (BizException invalidRow) {
                    // 行级事务已回滚，下条候选仍用本批开始时解析的版本，不降级覆盖并发编辑。
                    errors.add(new ListingImportRowError(row.rowNumber(), invalidRow.getMessage()));
                }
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
            throw SaleError.LISTING_IMPORT_FILE_REQUIRED.field("file");
        }
        if (file.getSize() > ListingWorkbook.MAX_FILE_BYTES) {
            throw SaleError.LISTING_IMPORT_FILE_TOO_LARGE.field("file");
        }
        try (var input = file.getInputStream()) {
            byte[] data = input.readNBytes(ListingWorkbook.MAX_FILE_BYTES + 1);
            if (data.length > ListingWorkbook.MAX_FILE_BYTES) {
                throw SaleError.LISTING_IMPORT_FILE_TOO_LARGE.field("file");
            }
            return data;
        } catch (IOException unreadable) {
            throw SaleError.LISTING_IMPORT_FILE_UNREADABLE.field("file");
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
