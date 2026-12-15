package com.rigour.mall.operations.api;

public interface WarehouseStatistics {
    /** 校验误建仓是否已有经营统计引用。 */
    boolean references(long warehouseId);
}
