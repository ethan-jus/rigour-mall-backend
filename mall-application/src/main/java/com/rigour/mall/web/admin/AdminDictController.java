package com.rigour.mall.web.admin;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.dictionary.DictOption;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 系统公共数据字典查询接口（驱动后台全部业务下拉选项，禁止页面硬编码魔法值）。
 */
@Tag(name = "系统字典", description = "按字典编码批量获取启用状态的数据字典项")
@RestController
@RequestMapping("/api/admin/v1/system/dicts")
@PreAuthorize("isAuthenticated()")
public class AdminDictController {
    private static final Logger LOG = LoggerFactory.getLogger(AdminDictController.class);
    private static final Pattern CODE = Pattern.compile("[a-z0-9_.-]{1,64}");
    private final SystemDictionaries dictionaries;

    public AdminDictController(SystemDictionaries dictionaries) {
        this.dictionaries = dictionaries;
    }

    @Operation(operationId = "adminSystemDicts", summary = "按编码查询字典项，history=true 时包含停用的历史值",
            description = "按组校验首页 Banner、在售、订单、发票及会员页面全局权限。订单也可读取发票字典，会员可读发票状态和票种。默认只返回启用项。")
    @ApiResponse(responseCode = "200", description = "按类型编码分组的字典项")
    @ApiResponse(responseCode = "400", description = "字典编码格式或数量错误")
    @ApiResponse(responseCode = "401", description = "后台登录凭据无效")
    @ApiResponse(responseCode = "403", description = "缺少对应业务页面全局权限")
    @GetMapping
    public Map<String, List<DictOption>> listByCodes(
            @Parameter(hidden = true) @RequestAttribute Actor actor, HttpServletResponse response,
            @Parameter(description = "逗号分隔的字典编码，去重后最多 30 个", required = true,
                    example = "trade_order_status,trade_order_pay_mode,trade_order_payment_status,trade_order_item_status")
            @RequestParam(defaultValue = "") String codes,
            @RequestParam(defaultValue = "false") boolean history) {
        String traceId = UUID.randomUUID().toString();
        response.setHeader("X-Trace-Id", traceId);
        long start = System.nanoTime();
        long actorId = actor.access().id();
        try {
            List<String> requested = distinctCodes(codes);
            LOG.info("查询后台字典入参 traceId={} 员工编号={} 字典编码={}", traceId, actorId, requested);
            // 同一请求内逐组授权；任一组越权时整批拒绝，公共字典仍可独立查询。
            if (requested.stream().anyMatch(code -> !SystemDictionaries.readable(actor, code))) {
                throw BizException.forbidden("缺少对应业务页面全局权限");
            }
            var result = dictionaries.options(requested, history);
            LOG.info("查询后台字典出参 traceId={} 员工编号={} 字典项={} 耗时毫秒={}", traceId, actorId, result,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            return result;
        } catch (BizException ex) {
            LOG.warn("查询后台字典被拒绝 traceId={} 员工编号={} 状态码={} 原因={}",
                    traceId, actorId, ex.httpStatus(), ex.getMessage());
            throw ex;
        } catch (RuntimeException ex) {
            LOG.error("查询后台字典失败 traceId={} 员工编号={} 异常类型={}", traceId, actorId, ex.getClass().getSimpleName());
            throw ex;
        }
    }

    private static List<String> distinctCodes(String codes) {
        List<String> requested = Arrays.stream(codes.split(","))
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .map(code -> code.toLowerCase(Locale.ROOT))
                .distinct()
                .toList();
        if (requested.isEmpty() || requested.size() > 30 || !requested.stream().allMatch(CODE.asMatchPredicate())) {
            throw BizException.badRequest("请提供 1 至 30 个有效的字典编码");
        }
        return requested;
    }
}
