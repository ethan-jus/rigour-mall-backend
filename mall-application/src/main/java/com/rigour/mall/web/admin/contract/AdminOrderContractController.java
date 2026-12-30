package com.rigour.mall.web.admin.contract;

import com.rigour.mall.config.OrderRequestLogFilter;
import com.rigour.mall.contract.api.ContractError;
import com.rigour.mall.contract.api.TemplateEdition;
import com.rigour.mall.contract.api.TemplateProfile;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.trade.ContractSealUploads;
import com.rigour.mall.usecase.trade.ContractTemplateSettings;
import com.rigour.mall.usecase.trade.ManageOrderSettings;
import com.rigour.mall.usecase.trade.view.OrderContractDetail;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.util.WebUtils;

/** 合同模板配置和订单已关联合同读取。正文和印章不写入日志。 */
@RestController
@Tag(name = "订单合同")
@RequestMapping("/api/admin/v1")
@PreAuthorize("hasAuthority('orders.contractTemplates')")
public class AdminOrderContractController {
    private static final Logger LOG = LoggerFactory.getLogger(AdminOrderContractController.class);
    private static final String TEMPLATE = "/contract/templates/{templateCode}";
    private static final String CODE = "[A-Za-z0-9_-]{1,64}";
    private static final String CODE_MESSAGE = "合同模板编号仅支持 1 至 64 位英文字母、数字、下划线或短横线";
    private static final String PERMISSION = "orders.contractTemplates";
    private final ContractTemplateSettings templates;
    private final ContractSealUploads seals;
    private final ManageOrderSettings settings;

    AdminOrderContractController(ContractTemplateSettings templates, ManageOrderSettings settings,
                                 ContractSealUploads seals) {
        this.seals = seals;
        this.templates = templates;
        this.settings = settings;
    }

    @GetMapping("/contract/templates")
    @Operation(operationId = "orderAdminListContractTemplates", summary = "账期合同模板列表")
    List<TemplateProfile> list(@RequestAttribute Actor actor, HttpServletRequest request) {
        ManageOrderSettings.require(actor, PERMISSION);
        var rows = templates.profiles();
        OrderRequestLogFilter.result(request, Map.of("模板数", rows.size(),
                "模板编码", rows.stream().map(TemplateProfile::templateCode).toList()));
        return rows;
    }

    @GetMapping(TEMPLATE)
    @Operation(operationId = "orderAdminGetContractTemplate", summary = "账期合同模板详情")
    TemplateProfile get(@RequestAttribute Actor actor, HttpServletRequest request,
                        @PathVariable @Pattern(regexp = CODE, message = CODE_MESSAGE) String templateCode) {
        ManageOrderSettings.require(actor, PERMISSION);
        return summary(request, templates.profile(templateCode));
    }

    @GetMapping(TEMPLATE + "/versions/{versionId}")
    @Operation(operationId = "orderAdminGetTemplateVersion", summary = "账期合同模板版本详情")
    TemplateEdition edition(@RequestAttribute Actor actor, HttpServletRequest request,
                            @PathVariable @Pattern(regexp = CODE, message = CODE_MESSAGE) String templateCode,
                            @PathVariable @Positive(message = "合同版本编号必须大于零") long versionId) {
        ManageOrderSettings.require(actor, PERMISSION);
        var value = templates.edition(templateCode, versionId);
        OrderRequestLogFilter.result(request, Map.of("模板", templateCode, "版本号", value.versionNo(), "状态", value.status()));
        return value;
    }

    @PostMapping(TEMPLATE + "/versions")
    @Operation(operationId = "orderAdminConfirmTemplate", summary = "账期合同模板版本确认",
            description = "乙方、正文和电子章一起保存为待生效版本，生效需单独操作。")
    TemplateProfile confirm(@RequestAttribute Actor actor, HttpServletRequest request,
                            @PathVariable @Pattern(regexp = CODE, message = CODE_MESSAGE) String templateCode,
                            @Valid @RequestBody ConfirmTemplateRequest body) {
        long actorId = ManageOrderSettings.require(actor, PERMISSION);
        LOG.info("确认合同入参 traceId={} 操作人={} 模板={} 版本={} 正文长度={}", MDC.get("orderTraceId"),
                actorId, templateCode, body.version(), body.content().length());
        return summary(request, templates.confirm(templateCode, body.version(), body.content(), body.sellerName(), null,
                Boolean.TRUE.equals(body.removeSeal()), actorId));
    }

    @PostMapping(value = TEMPLATE + "/versions/with-seal", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(operationId = "orderAdminConfirmSealedTemplate", summary = "账期合同模板盖章版本确认",
            description = "提交乙方、正文和一张私有 PNG 电子章，仅确认待生效版本。省略乙方时沿用原值。")
    TemplateProfile confirmWithSeal(@RequestAttribute Actor actor, HttpServletRequest request,
                                    @PathVariable @Pattern(regexp = CODE, message = CODE_MESSAGE) String templateCode,
                                    @RequestParam("version") @Positive(message = "合同版本号无效，请刷新后重试") int version,
                                    @RequestParam("content") @NotBlank(message = "请填写合同正文")
                                    @Size(max = 50000, message = "合同正文不能超过 50000 个字符") String content,
                                    @Parameter(description = "乙方（供货方）名称，省略时沿用原值，首次默认瑞盖体育商城")
                                    @RequestParam(value = "sellerName", required = false)
                                    @Size(max = 200, message = "乙方名称不能超过 200 个字符") String sellerName,
                                    @RequestPart("file") MultipartFile file) {
        long actorId = ManageOrderSettings.require(actor, PERMISSION);
        var multipart = WebUtils.getNativeRequest(request, MultipartHttpServletRequest.class);
        if (multipart == null || multipart.getMultiFileMap().size() != 1 || multipart.getFiles("file").size() != 1) {
            throw ContractError.SEAL_IMAGE_INVALID.field("file");
        }
        LOG.info("确认合同电子章入参 traceId={} 操作人={} 模板={} 版本={} 正文长度={} 文件字节={}",
                MDC.get("orderTraceId"), actorId, templateCode, version, content.length(), file.getSize());
        return summary(request, seals.confirm(templateCode, version, content, sellerName, file, actorId));
    }

    @PostMapping(TEMPLATE + "/versions/{versionId}/publication")
    @Operation(operationId = "orderAdminPublishTemplate", summary = "账期合同模板版本生效",
            description = "只允许已确认的版本生效，历史订单合同保持原版本。")
    TemplateProfile publish(@RequestAttribute Actor actor, HttpServletRequest request,
                            @PathVariable @Pattern(regexp = CODE, message = CODE_MESSAGE) String templateCode,
                            @PathVariable @Positive(message = "合同版本编号必须大于零") long versionId,
                            @Valid @RequestBody PublishTemplateRequest body) {
        long actorId = ManageOrderSettings.require(actor, PERMISSION);
        LOG.info("生效合同入参 traceId={} 操作人={} 模板={} 主档版本={} 待生效版本ID={}", MDC.get("orderTraceId"),
                actorId, templateCode, body.version(), versionId);
        return summary(request, templates.publish(templateCode, body.version(), versionId, actorId));
    }

    @GetMapping("/trade/orders/{orderNo}/contract/template-reference")
    @PreAuthorize("hasAuthority('orders') and hasAuthority('orders.contractTemplates')")
    @Operation(operationId = "orderAdminTemplateReference", summary = "账期订单参考模板关联查询",
            description = "按原订单协议定位模板编码。无唯一有效关联时返回 404。仅供参考，不生成或替代历史合同。")
    ManageOrderSettings.OrderTemplateReference templateReference(@RequestAttribute Actor actor,
            HttpServletRequest request, HttpServletResponse response, @PathVariable String orderNo) {
        response.setHeader("Cache-Control", "private, no-store");
        var reference = settings.templateReference(actor, orderNo);
        OrderRequestLogFilter.result(request, Map.of("订单号", reference.orderNo(), "参考模板", reference.templateCode()));
        return reference;
    }

    @GetMapping("/trade/orders/{orderNo}/contract")
    @PreAuthorize("hasAuthority('orders')")
    @Operation(operationId = "orderAdminOrderContract", summary = "销售订单账期合同查询",
            description = "按原订单读取合同全文及可用分区。旧合同以原文为准，不用当前模板补写。")
    OrderContractDetail agreement(@RequestAttribute Actor actor, HttpServletRequest request,
                                  HttpServletResponse response, @PathVariable String orderNo) {
        response.setHeader("Cache-Control", "private, no-store");
        var agreement = settings.contract(actor, orderNo);
        OrderRequestLogFilter.result(request, Map.of("订单号", agreement.orderNo(), "合同号", agreement.contractNo(),
                "状态", agreement.status(), "账期天数", agreement.creditDays()));
        return agreement;
    }

    private static TemplateProfile summary(HttpServletRequest request, TemplateProfile profile) {
        OrderRequestLogFilter.result(request, Map.of("模板", profile.templateCode(), "主档版本", profile.version(),
                "有生效版本", profile.active() != null, "有待生效版本", profile.candidate() != null));
        return profile;
    }
}
