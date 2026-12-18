package com.rigour.mall.web.admin.catalog;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.rigour.mall.catalog.api.ProductDirectory;
import com.rigour.mall.catalog.api.ProductDirectory.*;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.usecase.dictionary.MasterDataOptions;
import com.rigour.mall.web.admin.MasterDataMapper;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ProductEditTest {
    private final ProductDirectory products = mock(ProductDirectory.class);
    private final MasterDataMapper references = mock(MasterDataMapper.class);
    private final AdminProductController controller = new AdminProductController(products,
            mock(StaffPlatform.class), references, null, null, null, mock(MasterDataOptions.class));
    private final StaffPlatform.Actor actor = new StaffPlatform.Actor(new StaffPlatform.Access(
            1, "test", "测试", 1, false, List.of(), Set.of(), Set.of(),
            Map.of("products.edit", StaffPlatform.Scope.ALL)), "");

    @Test
    void editingWithoutStatusGrantCanOmitDisabledSkuButCannotRestoreItOrRemoveActiveSku() {
        var item = mock(ProductItem.class);
        when(item.version()).thenReturn(1L);
        when(item.name()).thenReturn("台呢");
        var detail = new ProductDetail(item, List.of(), List.of(
                sku(1001, SkuStatus.ENABLED), sku(1002, SkuStatus.DISABLED)));
        when(products.get(5)).thenReturn(detail);
        when(products.update(eq(5L), eq(1L), any(), eq(1L))).thenReturn(detail);
        controller.update(actor, 5, request(List.of(input(1001))));
        assertThatThrownBy(() -> controller.update(actor, 5, request(List.of(input(1001), input(1002)))))
                .isInstanceOf(BizException.class).hasMessageContaining("规格");
        assertThatThrownBy(() -> controller.update(actor, 5, request(List.of())))
                .isInstanceOf(BizException.class).hasMessageContaining("规格");
        verify(products, times(1)).update(eq(5L), eq(1L), any(), eq(1L));
    }

    private static ProductSkuItem sku(long id, SkuStatus status) {
        return new ProductSkuItem(id, "SKU" + id, "规格", null, null, 1, "PIECE", 1, "", status, 1);
    }

    private static SkuInput input(long id) {
        return new SkuInput(id, "SKU" + id, "规格", null, null, 1, "PIECE", 1, "", SkuStatus.ENABLED);
    }

    private static AdminProductController.SaveProductRequest request(List<SkuInput> skus) {
        return new AdminProductController.SaveProductRequest(1L, null, "台呢", null, 1L,
                null, null, null, null, "件", null, 1, null, false, null, null, null,
                null, null, List.of(), skus);
    }
}
