package com.rigour.mall.contract.api;

/** 订单合同模板版本的确认与发布状态。 */
public enum TemplateState {
    /** 已确认，尚未用于新订单。 */
    DRAFT,
    /** 当前生效，供下单时锁定版本。 */
    ACTIVE,
    /** 已替换，保留给引用此版本的历史合同。 */
    RETIRED
}
