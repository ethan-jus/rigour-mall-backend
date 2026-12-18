package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.integration.sms.OrderApprovalSms;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 选项、预结算与发送验证码使用相同配置。误配置只关闭验证码发送。 */
@Component
final class ApprovalChannel {
    private final OrderApprovalSms sms;
    private final int codeLength;

    ApprovalChannel(OrderApprovalSms sms, @Value("${mall.sms.code-length:6}") String length) {
        this.sms = sms;
        this.codeLength = length.matches("[4-6]") ? Integer.parseInt(length) : 0;
    }

    boolean ready() { return codeLength > 0 && sms.ready(); }

    int codeLength() { return codeLength; }

    void send(String phone, String challenge, String code) { sms.send(phone, challenge, code); }
}
