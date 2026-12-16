package com.rigour.mall.web.admin.masterdata;

import static com.rigour.mall.foundation.tabular.ExportColumns.column;

import com.rigour.mall.customer.api.ClubDirectory;
import com.rigour.mall.customer.api.ClubDirectory.ClubItem;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.foundation.tabular.ExportColumns;
import com.rigour.mall.foundation.tabular.ImportColumns.Row;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.usecase.dictionary.DictOption;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.masterdata.WorkbookImports;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "俱乐部批量操作")
@RestController
@RequestMapping("/api/admin/v1/master-data/clubs")
public class ClubWorkbookController extends MasterWorkbookController<ClubItem, ClubWorkbookController.Filter> {
    public record Filter(String keyword, String levelCode, Boolean ordered, String cityCode, ClubDirectory.ClubStatus status) {}

    private final ClubDirectory clubs;
    private final SystemDictionaries dictionaries;

    public ClubWorkbookController(WorkbookImports imports, StaffPlatform staff,
            ClubDirectory clubs, SystemDictionaries dictionaries) {
        super("clubs", "CLUB", List.of("俱乐部编码*", "俱乐部名称*", "负责人姓名*", "负责人电话*",
                "省编码*", "市编码*", "区县编码*", "详细地址*", "等级编码", "店长姓名", "店长电话"), imports, staff);
        this.clubs = clubs;
        this.dictionaries = dictionaries;
    }

    @Override
    protected Consumer<Row> importer(long operator) {
        return row -> {
            // 编码是业务唯一键。首版只允许新建，禁止用旧表更新采购身份、等级或附件。
            String name = row.get("店长姓名");
            String phone = row.get("店长电话");
            var managers = name.isEmpty() && phone.isEmpty()
                    ? List.<ClubDirectory.ManagerInput>of() : List.of(new ClubDirectory.ManagerInput(name, phone));
            clubs.create(new ClubDirectory.ClubSaveCommand(row.get("俱乐部编码"), null, row.get("俱乐部名称"),
                    ClubDirectory.ClubStatus.ENABLED, row.get("等级编码"), row.get("省编码"), row.get("市编码"),
                    row.get("区县编码"), row.get("详细地址"), row.get("负责人姓名"), row.get("负责人电话"),
                    null, null, null, managers, null), operator);
        };
    }

    private static String mask(String phone) {
        return phone != null && phone.matches("[0-9]{11}") ? phone.substring(0, 3) + "****" + phone.substring(7) : "";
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
                column("俱乐部编码", ClubItem::clubCode), column("俱乐部名称", ClubItem::name),
                column("省份", ClubItem::provinceName), column("城市", ClubItem::cityName),
                column("负责人", ClubItem::ownerName), column("负责人电话（脱敏）", c -> mask(c.ownerPhone())),
                column("等级", c -> tiers.getOrDefault(c.levelCode(), c.levelCode())),
                column("已购商品总数", ClubItem::goodsCount), column("已购金额", ClubItem::paidAmount),
                column("已购订单数", ClubItem::paidOrderCount), column("账期订单数", ClubItem::accountOrderCount),
                column("账期未付金额", ClubItem::accountUnpaidAmount), column("售后数量", ClubItem::afterSaleCount),
                column("申请开票数量", ClubItem::invoiceCount),
                column("状态", c -> c.status() == ClubDirectory.ClubStatus.ENABLED ? "启用" : "停用")));
    }
}
