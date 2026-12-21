package com.rigour.mall.integration.sms;

/** 负责人短信通道，调用者须已复核负责人号码，且不得在数据库事务内调用外部服务。 */
public interface OrderApprovalSms {
    /** 仅检查本地渠道配置，不代表上游已实际受理消息。 */
    boolean ready();

    /** 仅在单条目标号码、挑战号与成功受理回执均匹配时返回，否则抛业务异常，不能自动重发。validMinutes 仅单参数模板传空。 */
    void send(String phone, String challengeNo, String code, Integer validMinutes);
}
