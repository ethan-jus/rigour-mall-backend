package com.rigour.mall.web.callback.wechatpay;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.rigour.mall.integration.wechatpay.WechatPayException;
import com.rigour.mall.usecase.payment.WechatCallbackService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 微信支付结果回调入口。控制器自行捕获全部异常并返回原生 JSON 应答，
 * 不经过全局 ProblemDetail 处理；原始报文仅交给验签解密服务，不在此解析或记录。
 */
@RestController
@RequestMapping("/api/callback/v1/wechatpay")
@Tag(name = "微信支付回调")
class WechatPayCallbackController {
    private static final Logger LOG = LoggerFactory.getLogger(WechatPayCallbackController.class);
    private static final byte[] SUCCESS_BODY = "{\"code\":\"SUCCESS\",\"message\":\"成功\"}".getBytes(UTF_8);
    private static final byte[] FAIL_BODY = "{\"code\":\"FAIL\",\"message\":\"已拒绝\"}".getBytes(UTF_8);

    private final WechatCallbackService callbacks;

    WechatPayCallbackController(WechatCallbackService callbacks) {
        this.callbacks = callbacks;
    }

    @Operation(summary = "接收微信支付结果通知",
            description = "校验平台公钥序列号、时间戳与原始报文签名，解密后按商户单号入账；重复通知幂等。")
    @PostMapping("/payments")
    ResponseEntity<byte[]> payment(@RequestHeader HttpHeaders headers,
                                   @RequestBody(required = false) byte[] body) {
        return execute(() -> callbacks.handlePayment(single(headers, "Wechatpay-Timestamp"),
                single(headers, "Wechatpay-Nonce"), single(headers, "Wechatpay-Signature"),
                single(headers, "Wechatpay-Serial"), body));
    }

    @Operation(summary = "接收微信退款结果通知",
            description = "校验验签头与原始报文签名，解密后校验商户号、退款单号与金额，仅触发该退款单一次核对。")
    @PostMapping("/refunds")
    ResponseEntity<byte[]> refund(@RequestHeader HttpHeaders headers,
                                  @RequestBody(required = false) byte[] body) {
        return execute(() -> callbacks.handleRefund(single(headers, "Wechatpay-Timestamp"),
                single(headers, "Wechatpay-Nonce"), single(headers, "Wechatpay-Signature"),
                single(headers, "Wechatpay-Serial"), body));
    }

    private ResponseEntity<byte[]> execute(Runnable handler) {
        try {
            handler.run();
            return respond(HttpStatus.OK, SUCCESS_BODY);
        } catch (WechatPayException error) {
            if (error.kind() == WechatPayException.Kind.DISABLED) {
                LOG.warn("微信支付未启用，拒绝回调");
                return respond(HttpStatus.SERVICE_UNAVAILABLE, FAIL_BODY);
            }
            if (error.kind() == WechatPayException.Kind.REJECTED) {
                int status = "CALLBACK_UNAUTHORIZED".equals(error.upstreamCode())
                        ? HttpStatus.UNAUTHORIZED.value() : HttpStatus.BAD_REQUEST.value();
                return respond(HttpStatus.valueOf(status), FAIL_BODY);
            }
            LOG.error("微信支付回调处理失败，错误码={}", error.upstreamCode());
            return respond(HttpStatus.INTERNAL_SERVER_ERROR, FAIL_BODY);
        } catch (RuntimeException error) {
            LOG.error("微信支付回调处理异常，异常类型={}", error.getClass().getSimpleName());
            return respond(HttpStatus.INTERNAL_SERVER_ERROR, FAIL_BODY);
        }
    }

    private static String single(HttpHeaders headers, String name) {
        List<String> values = headers.get(name);
        return values != null && values.size() == 1 ? values.getFirst() : null;
    }

    private static ResponseEntity<byte[]> respond(HttpStatus status, byte[] body) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Cache-Control", "no-store")
                .body(body);
    }
}
