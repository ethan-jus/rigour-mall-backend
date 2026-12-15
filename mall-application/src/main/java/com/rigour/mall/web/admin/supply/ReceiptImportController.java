package com.rigour.mall.web.admin.supply;

import com.rigour.mall.catalog.api.SkuDirectory;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.WarehouseDirectory;
import com.rigour.mall.usecase.supply.SupplyAccess;
import com.rigour.mall.web.admin.ExcelExport;
import com.rigour.mall.web.admin.supply.SupplyController.Product;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "库存批量入库")
@RestController
@RequestMapping("/api/admin/v1/supply/warehouses/{id}/receipts")
@PreAuthorize("hasAuthority('warehouseDetail.receive')")
class ReceiptImportController {
    record Preview(Product sku, String inputUnit, int inputQty) {}
    private final WarehouseDirectory warehouses;
    private final SkuDirectory skus;
    private final InventoryProducts products;

    ReceiptImportController(WarehouseDirectory warehouses, SkuDirectory skus, InventoryProducts products) {
        this.warehouses = warehouses;
        this.skus = skus;
        this.products = products;
    }

    private void requireWarehouse(Actor actor, long id) {
        var warehouse = warehouses.get(SupplyAccess.units(actor, "warehouseDetail", "warehouseDetail.receive"), id);
        if (!"ENABLED".equals(warehouse.status())) {
            throw BizException.notFound("仓库已停用");
        }
    }

    @Operation(summary = "下载入库商品 Excel 模板，SKU 编码列须填写文本")
    @GetMapping(value = "/template", produces = ExcelExport.MIME)
    void template(@RequestAttribute Actor actor, @PathVariable long id, HttpServletResponse response)
            throws IOException {
        requireWarehouse(actor, id);
        try (var excel = new ExcelExport(ReceiptFile.HEADER)) {
            excel.textColumn(0);
            excel.write(response, "receive.xlsx");
        }
    }

    @Operation(summary = "预览 XLSX、XLS 或 CSV 入库明细，不写库存。最多 500 行、1 MiB")
    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    List<Preview> preview(@RequestAttribute Actor actor, @PathVariable long id, @RequestParam MultipartFile file)
            throws IOException {
        requireWarehouse(actor, id);
        if (file.isEmpty() || file.getSize() > 1024 * 1024 || file.getOriginalFilename() == null) {
            throw BizException.badRequest("请选择不超过 1 MiB 的入库文件");
        }
        var rows = ReceiptFile.parse(file.getOriginalFilename(), file.getBytes());
        var codes = rows.stream().map(ReceiptFile.Line::code).distinct().toList();
        var lookup = products.describe(skus.byCodes(codes)).stream()
                .collect(Collectors.toMap(Product::skuCode, Function.identity()));
        return rows.stream().map(row -> {
            var sku = lookup.get(row.code());
            if (sku == null) {
                throw BizException.badRequest("第 " + row.number() + " 行 SKU 编码无效或已停用");
            }
            if (row.unit().equals("BOX") && (long) row.qty() * sku.packQty() > Integer.MAX_VALUE) {
                throw BizException.badRequest("第 " + row.number() + " 行折合件数过大");
            }
            return new Preview(sku, row.unit(), row.qty());
        }).toList();
    }
}
