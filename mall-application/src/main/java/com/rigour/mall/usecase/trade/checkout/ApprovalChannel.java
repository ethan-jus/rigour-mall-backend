package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.integration.sms.OrderApprovalSms;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 选项、预结算与发送验证码使用相同配置。误配置只关闭验证码发送。 */
@Component
final class ApprovalChannel {
    private static final Duration MAX_VALIDITY = Duration.ofMinutes(30);
    private final OrderApprovalSms sms;
    private final int codeLength;
    private final String templateParams;

    ApprovalChannel(OrderApprovalSms sms, @Value("${mall.sms.code-length:6}") String length,
                    @Value("${mall.sms.template-params:CODE_MINUTES}") String templateParams) {
        this.sms = sms;
        this.codeLength = length.matches("[4-6]") ? Integer.parseInt(length) : 0;
        this.templateParams = templateParams;
    }

    boolean ready() {
        return codeLength > 0 && ("CODE_MINUTES".equals(templateParams) || "CODE".equals(templateParams)) && sms.ready();
    }

    int codeLength() { return codeLength; }

    record Validity(Instant expiresAt, Integer minutes) {}

    /** 从发起发送时起算。双参数模板只报完整分钟，短信、核验、建单用同一截止时间。 */
    Validity validity(Instant now, Instant quoteExpiry) {
        Instant limit = now.plus(MAX_VALIDITY);
        Instant deadline = quoteExpiry.isBefore(limit) ? quoteExpiry : limit;
        if (!now.isBefore(deadline)) {
            throw new BizException(ErrorCode.QUOTE_CHANGED, "报价已过期，请重新确认订单");
        }
        if ("CODE".equals(templateParams)) return new Validity(deadline, null);
        int minutes = (int) Duration.between(now, deadline).toMinutes();
        if (minutes < 1) {
            throw new BizException(ErrorCode.QUOTE_CHANGED, "报价剩余不足一分钟，请重新预结算后获取验证码");
        }
        return new Validity(now.truncatedTo(ChronoUnit.MICROS).plus(minutes, ChronoUnit.MINUTES), minutes);
    }

    void send(String phone, String challenge, String code, Validity validity) {
        sms.send(phone, challenge, code, validity.minutes());
    }
}
