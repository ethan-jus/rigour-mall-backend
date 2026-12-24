package com.rigour.mall.usecase.trade;

import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.stereotype.Component;

/** 小程序列表、详情与汇总共用北京时间业务日，日期不由客户端传入。 */
@Component
public class CreditReminderCalendar {
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");

    public LocalDate today() {
        return LocalDate.now(BEIJING);
    }
}
