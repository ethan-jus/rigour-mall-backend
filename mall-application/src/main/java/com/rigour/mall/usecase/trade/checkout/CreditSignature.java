package com.rigour.mall.usecase.trade.checkout;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 只允许提交本人手写的 PNG 和经过本人阅读确认的服务端预览摘要。 */
public record CreditSignature(
        @Schema(description = "原样回传本次已阅读并同意的 contractPreview.agreementDigest。")
        @NotNull(message = "请先阅读并确认本单合同")
        @Pattern(regexp = "[a-f0-9]{64}", message = "请重新核对本单合同") String agreementDigest,
        @Schema(description = "本人当次手签的单帧 PNG Base64。支持不同画布，解码后最多 2 MiB，总像素不超过 16777216。"
                + "等比放入 240×84 点的签名框后短边至少 1 点。须有有效笔迹，禁止上传链接或历史签名。")
        @NotBlank(message = "请在签名区域手写签名")
        @Size(max = 2796226, message = "手写签名图片超过 2 MiB，请重新签署") String signaturePngBase64) {
    @Override public String toString() { return "CreditSignature[已隐藏]"; }
}
