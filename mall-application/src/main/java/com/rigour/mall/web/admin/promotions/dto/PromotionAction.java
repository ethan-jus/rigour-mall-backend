package com.rigour.mall.web.admin.promotions.dto;

/** 当前后台账号在促销规则上可以执行的操作。 */
public enum PromotionAction {
    /** 编辑规则条件、赠品及金额门槛。 */
    EDIT,
    /** 删除未曾生效的普通买赠规则。 */
    DELETE,
    /** 将已保存的活动切换为生效状态。 */
    ACTIVATE,
    /** 取消实际生效，规则回到未生效状态。 */
    DEACTIVATE,
    /** 开启默认满额赠配置。 */
    ENABLE_DEFAULT,
    /** 关闭默认满额赠并保留配置。 */
    DISABLE_DEFAULT
}
