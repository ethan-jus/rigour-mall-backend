package com.rigour.mall.catalog.api.enums;

/** 后台货架页面依据员工权限和当前状态展示的操作。 */
public enum ListingAction {
    /** 查看货架及图文、规格和状态信息。 */
    VIEW,

    /** 维护售卖单位、箱规、商品描述和图集。 */
    EDIT,

    /** 可在编辑时更换从未发布且没有外部引用的草稿规格。 */
    CHANGE_SKU,

    /** 发布待发布商品，或恢复停售商品的销售。提交时重新校验主档和图集。 */
    PUBLISH,

    /** 将已发布货架撤回待发布状态，同时从小程序公开目录移除。 */
    UNPUBLISH,

    /** 将已发布货架标记为停售，停止小程序新的购买。 */
    OFF_SHELF,

    /** 删除处于待发布状态且从未发布的草稿。 */
    DELETE
}
