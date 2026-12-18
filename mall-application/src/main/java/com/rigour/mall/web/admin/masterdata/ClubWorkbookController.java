package com.rigour.mall.web.admin.masterdata;

import static com.rigour.mall.foundation.tabular.ExportColumns.column;

import com.rigour.mall.customer.api.ClubDirectory.ClubItem;
import com.rigour.mall.customer.api.ClubDirectory;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.foundation.tabular.ExportColumns;
import com.rigour.mall.foundation.tabular.ImportColumns.Row;
import com.rigour.mall.foundation.tabular.ImportColumns;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.usecase.dictionary.DictOption;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.masterdata.WorkbookImports;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "俱乐部批量操作")
@RestController
@RequestMapping("/api/admin/v1/master-data/clubs")
public class ClubWorkbookController extends MasterWorkbookController<ClubItem, ClubWorkbookController.Filter> {
    public record Filter(String keyword, String levelCode, Boolean ordered, String cityCode, ClubDirectory.ClubStatus status) {}

    private static final ImportColumns COLUMNS = new ImportColumns(List.of(
            "俱乐部编码*", "俱乐部名称*", "负责人姓名*", "负责人电话*", "省编码*", "市编码*", "区县编码*",
            "详细地址*", "等级编码", "店长姓名*", "店长电话*"));
    private final WorkbookImports imports;
    private final ClubDirectory clubs;
    private final SystemDictionaries dictionaries;

    public ClubWorkbookController(WorkbookImports imports, StaffPlatform staff,
            ClubDirectory clubs, SystemDictionaries dictionaries) {
        super("clubs", "CLUB", COLUMNS.headers(), imports, staff);
        this.imports = imports;
        this.clubs = clubs;
        this.dictionaries = dictionaries;
    }

    @Override
    @Operation(summary = "按编码批量新增俱乐部，跳过已有编码和文件内重复编码")
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result upload(@RequestAttribute Actor actor, @RequestParam("file") MultipartFile file) throws IOException {
        var permissions = actor.access().permissions();
        if (permissions.get("clubs") != Scope.ALL || permissions.get("clubs.create") != Scope.ALL
                || permissions.get("clubs.import") != Scope.ALL) {
            throw BizException.forbidden("没有俱乐部批量导入权限");
        }
        var batch = ClubImportReader.read(COLUMNS, file);
        var codes = batch.rows().stream().map(ClubWorkbookController::code).distinct().toList();
        var seen = new HashSet<>(clubs.existingCodes(codes));
        var rows = batch.rows().stream().filter(row -> seen.add(code(row))).toList();
        if (rows.isEmpty()) return new Result(0);
        // 创建仍校验唯一键，预查后若发生并发冲突则整批回滚，不覆盖采购身份。
        return new Result(imports.save(actor, "CLUB", batch.bytes(), rows, importer(actor.access().id())));
    }

    private static String code(Row row) {
        return row.get("俱乐部编码").toUpperCase(Locale.ROOT);
    }

    @Override
    protected Consumer<Row> importer(long operator) {
        return row -> {
            var managers = List.of(new ClubDirectory.ManagerInput(row.get("店长姓名"), row.get("店长电话")));
            clubs.create(new ClubDirectory.ClubSaveCommand(row.get("俱乐部编码"), null, row.get("俱乐部名称"),
                    ClubDirectory.ClubStatus.ENABLED, row.get("等级编码"), row.get("省编码"), row.get("市编码"),
                    row.get("区县编码"), row.get("详细地址"), row.get("负责人姓名"), row.get("负责人电话"),
                    null, null, null, managers, null), operator);
        };
    }

    private static String mask(String phone) {
        return phone != null && phone.matches("[0-9]{11}") ? phone.substring(0, 3) + "****" + phone.substring(7) : "";
    }

    private static String region(ClubItem c) {
        String province = c.provinceName();
        String city = c.cityName();
        if (province == null || province.isBlank()) return city == null || city.isBlank() ? "未填写" : city;
        return city == null || city.isBlank() || province.equals(city) ? province : province + " / " + city;
    }

    @Override
    protected PageResponse<ClubItem> page(Filter f, int page, int size) {
        return clubs.list(new ClubDirectory.ClubFilter(f.keyword(), f.levelCode(), f.ordered(),
                f.cityCode(), f.status(), page, size));
    }

    @Override
    protected ExportColumns<ClubItem> exportColumns() {
        var tiers = dictionaries.options(List.of("club_tier"), true).get("club_tier").stream()
                .collect(Collectors.toMap(DictOption::code, DictOption::label));
        return new ExportColumns<ClubItem>(List.of(
                column("俱乐部名称", ClubItem::name), column("省市", ClubWorkbookController::region),
                column("负责人", ClubItem::ownerName), column("负责人电话", c -> mask(c.ownerPhone())),
                column("等级", c -> "NORMAL".equals(c.levelCode()) ? "0 级" : tiers.getOrDefault(c.levelCode(), c.levelCode() + " 级")),
                column("已购商品总数", ClubItem::goodsCount), column("已购金额", ClubItem::paidAmount),
                column("已购订单数", ClubItem::paidOrderCount), column("账期订单数", ClubItem::accountOrderCount),
                column("账期未付金额", ClubItem::accountUnpaidAmount), column("售后数量", ClubItem::afterSaleCount),
                column("申请开票数量", ClubItem::invoiceCount)));
    }
}
