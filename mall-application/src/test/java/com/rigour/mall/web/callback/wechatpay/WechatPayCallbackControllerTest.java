package com.rigour.mall.web.callback.wechatpay;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rigour.mall.integration.wechatpay.WechatPayException;
import com.rigour.mall.usecase.payment.WechatCallbackService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class WechatPayCallbackControllerTest {
    private static final byte[] BODY = "{\"resource_type\":\"encrypt-resource\"}".getBytes(UTF_8);

    @Test
    void returnsNativeSuccessJsonOnHandledCallback() throws Exception {
        var callbacks = mock(WechatCallbackService.class);
        var mvc = mvc(callbacks);

        mvc.perform(request())
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string("{\"code\":\"SUCCESS\",\"message\":\"成功\"}"));

        verify(callbacks).handlePayment("1766368800", "nonce", "signature", "PUB_KEY_ID_TEST", BODY);
    }

    @Test
    void refundEndpointReturnsNativeJsonAndMapsUnauthorized() throws Exception {
        var callbacks = mock(WechatCallbackService.class);
        mvc(callbacks).perform(request("/api/callback/v1/wechatpay/refunds"))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"code\":\"SUCCESS\",\"message\":\"成功\"}"));
        verify(callbacks).handleRefund("1766368800", "nonce", "signature", "PUB_KEY_ID_TEST", BODY);

        var failing = mock(WechatCallbackService.class);
        doThrow(WechatPayException.rejected("CALLBACK_UNAUTHORIZED"))
                .when(failing).handleRefund(any(), any(), any(), any(), any());
        mvc(failing).perform(request("/api/callback/v1/wechatpay/refunds"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string("{\"code\":\"FAIL\",\"message\":\"已拒绝\"}"));
    }

    @Test
    void mapsUnauthorizedTo401NativeFailJson() throws Exception {
        var callbacks = mock(WechatCallbackService.class);
        doThrow(WechatPayException.rejected("CALLBACK_UNAUTHORIZED"))
                .when(callbacks).handlePayment(any(), any(), any(), any(), any());

        mvc(callbacks).perform(request())
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string("{\"code\":\"FAIL\",\"message\":\"已拒绝\"}"));
    }

    @Test
    void mapsBadRequestTo400NativeFailJson() throws Exception {
        var callbacks = mock(WechatCallbackService.class);
        doThrow(WechatPayException.rejected("CALLBACK_BAD_REQUEST"))
                .when(callbacks).handlePayment(any(), any(), any(), any(), any());

        mvc(callbacks).perform(request())
                .andExpect(status().isBadRequest())
                .andExpect(content().string("{\"code\":\"FAIL\",\"message\":\"已拒绝\"}"));
    }

    @Test
    void mapsDisabledTo503AndUnexpectedTo500NativeFailJson() throws Exception {
        var disabled = mock(WechatCallbackService.class);
        doThrow(WechatPayException.disabled()).when(disabled).handlePayment(any(), any(), any(), any(), any());
        mvc(disabled).perform(request()).andExpect(status().isServiceUnavailable());

        var failing = mock(WechatCallbackService.class);
        doThrow(WechatPayException.unknown("NETWORK_ERROR", "失败"))
                .when(failing).handlePayment(any(), any(), any(), any(), any());
        var response = mvc(failing).perform(request()).andExpect(status().isInternalServerError())
                .andExpect(content().string("{\"code\":\"FAIL\",\"message\":\"已拒绝\"}")).andReturn().getResponse();
        assertThat(response.getContentType()).startsWith("application/json");

        var broken = mock(WechatCallbackService.class);
        doThrow(new IllegalStateException("boom")).when(broken).handlePayment(any(), any(), any(), any(), any());
        mvc(broken).perform(request()).andExpect(status().isInternalServerError())
                .andExpect(content().string("{\"code\":\"FAIL\",\"message\":\"已拒绝\"}"));
    }

    private static MockMvc mvc(WechatCallbackService callbacks) {
        return MockMvcBuilders.standaloneSetup(new WechatPayCallbackController(callbacks)).build();
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request() {
        return request("/api/callback/v1/wechatpay/payments");
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request(String path) {
        return post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Wechatpay-Timestamp", "1766368800")
                .header("Wechatpay-Nonce", "nonce")
                .header("Wechatpay-Signature", "signature")
                .header("Wechatpay-Serial", "PUB_KEY_ID_TEST")
                .content(BODY);
    }
}
