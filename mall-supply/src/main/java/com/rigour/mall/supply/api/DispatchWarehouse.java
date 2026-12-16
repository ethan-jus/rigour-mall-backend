package com.rigour.mall.supply.api;

/**
 * 仓库业务编码及其发货身份。订单仅保存编码，按编码批量回读名称。
 *
 * @param warehouseCode 唯一仓库编码
 * @param warehouseName 仓库名称
 * @param headquarters 是否总部仓，非总部候选仅含收货城市的区域仓
 */
public record DispatchWarehouse(String warehouseCode, String warehouseName, boolean headquarters) {
    /** 沿用仓储接口的稳定顺序。没有可用总部仓时，保留待分配状态。 */
    public static String preferredHeadquarters(java.util.List<DispatchWarehouse> candidates) {
        return candidates.stream().filter(DispatchWarehouse::headquarters).map(DispatchWarehouse::warehouseCode)
                .filter(code -> code != null && !code.isBlank()).findFirst().orElse(null);
    }
}
