package com.rigour.mall.contract.api;

import java.util.List;
import java.util.Map;

/** 运营人员确认合同内容和独立发布版本的业务入口。 */
public interface TemplateManagement {
    /** 保存新的支付档位时，在同一事务中建立对应的空模板主档。 */
    void ensureProfiles(Map<String, String> titles, long actorId);

    /** 仅供私桶附件绑定已存在的合同模板主档。 */
    long profileId(String templateCode);

    /** 一次读取各模板的当前版本与待生效版本，未配置内容时相应版本为空。 */
    List<TemplateProfile> profiles();

    /** 按模板编码查配置，模板不存在返回资源不存在。 */
    TemplateProfile profile(String code);

    /** 读取主档下特定版本，跨模板引用视为不存在。 */
    TemplateEdition edition(String code, long id);

    /** 通过版本校验后新增待生效正文，非法变量或过期配置禁止写入。 */
    TemplateProfile confirm(String code, int version, String content, String sellerName, String sealImage, boolean removeSeal, long actor);

    /** 仅允许发布当前主档的待生效版本，原生效版本归档供历史订单使用。 */
    TemplateProfile publish(String code, int version, long id, long actor);

    /** 从订单协议读取原模板编码。即使历史模板版本缺档，也不得从当前账期档位推断。 */
    String referenceTemplateCode(String orderNo);

    /** 根据已授权订单查签约资料，不接受客户端传入的内部主键。 */
    OrderContractView agreement(String orderNo);
}
