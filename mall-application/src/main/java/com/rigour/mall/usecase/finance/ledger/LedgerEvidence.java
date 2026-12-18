package com.rigour.mall.usecase.finance.ledger;

import com.rigour.mall.finance.api.ledger.FinanceLedgers;
import com.rigour.mall.finance.api.ledger.LedgerBalance;
import com.rigour.mall.finance.api.ledger.LedgerVoucherFile;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.FinanceFiles;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;

/** 私有凭证不用前端提交的 URL。上传凭据只认可当前员工、当前单据和上传时的账款版本。 */
@Service
public class LedgerEvidence {
    private static final Logger LOG = LoggerFactory.getLogger(LedgerEvidence.class);
    private final CreditEvidence contracts;
    private final FinanceFiles storage;
    private final FinanceLedgers ledgers;
    private final TradeOrderReads orders;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final ReceivableReturns returns;

    LedgerEvidence(FinanceFiles storage, FinanceLedgers ledgers, TradeOrderReads orders,
                   StringRedisTemplate redis, ObjectMapper json, ReceivableReturns returns, CreditEvidence contracts) {
        this.contracts = contracts;
        this.storage = storage;
        this.ledgers = ledgers;
        this.orders = orders;
        this.redis = redis;
        this.json = json;
        this.returns = returns;
    }

    /** 账款业务权限和状态先于 COS 写入验证。上传不占用账款事务，也不变更金额。 */
    public LedgerAttachment upload(Actor actor, String no, boolean supplier, MultipartFile image) {
        String menu = supplier ? "payables" : "receivables";
        LedgerPolicy.require(actor, menu, null);
        var row = LedgerPolicy.existing(supplier ? ledgers.payable(no, false) : ledgers.receivable(no, false));
        boolean supplement = supplier && LedgerPolicy.supplementable(row);
        boolean allowed = supplement ? LedgerPolicy.granted(actor, "payables.supplement")
                : LedgerPolicy.granted(actor, menu + ".confirm")
                    || (!supplier && LedgerPolicy.granted(actor, "receivables.batchConfirm"));
        if (!allowed) {
            throw BizException.forbidden("无权为当前账款上传凭证");
        }
        if (!LedgerPolicy.open(row) && !supplement) {
            throw BizException.stateConflict("账款状态不支持上传凭证");
        }
        var order = supplier || row.orderNo() == null ? null : orders.find(row.orderNo());
        if (!supplier && (order == null || !LedgerPolicy.collectible(row, order,
                ledgers.collectionTransactions(List.of(row.orderNo()), false)))) {
            throw BizException.stateConflict("只有已放行且待全额确认的账期订单可以上传收款凭证");
        }
        if (!supplier) contracts.check(order, row, false);
        if (!supplier && returns.pending(row.orderNo())) {
            throw BizException.stateConflict(ReceivableReturns.BLOCK_REASON);
        }
        String name = image.getOriginalFilename();
        if (name == null || name.isBlank() || name.length() > 200 || name.contains("/") || name.contains("\\")
                || name.chars().anyMatch(Character::isISOControl) || image.isEmpty() || image.getSize() > 8L * 1024 * 1024) {
            throw BizException.badRequest("file", "请上传文件名有效、大小不超过 8 MiB 的凭证图片");
        }
        LOG.info("上传财务凭证，菜单={}，员工={}，文件字节数={}", menu, actor.access().id(), image.getSize());
        String ref = storage.upload(supplier ? "payable" : "receivable", image);
        LedgerAttachment attachment;
        try {
            attachment = signed(ref);
            var voucher = new LedgerVoucherFile(name, ref);
            redis.opsForValue().set(ticket(actor, row, attachment.file_key()), json.writeValueAsString(voucher),
                    Duration.ofMinutes(30));
        } catch (RuntimeException error) {
            storage.discard(ref);
            throw error;
        }
        LOG.info("财务凭证已上传，菜单={}，账款版本={}，有效分钟=30", menu, row.version());
        return attachment;
    }

    /** 已入账的私桶引用只在详情查询时签名。 */
    LedgerAttachment signed(String ref) {
        return new LedgerAttachment(json.readTree(ref).get("file_key").asString(), storage.url(ref));
    }

    List<LedgerVoucherFile> resolve(Actor actor, LedgerBalance row, List<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return List.of();
        }
        if (keys.size() > 10 || keys.stream().anyMatch(k -> k == null || k.isBlank() || k.length() > 512)
                || new HashSet<>(keys).size() != keys.size()) {
            throw BizException.badRequest("fileKeys", "凭证照片最多十张，不得为空或重复");
        }
        var tickets = keys.stream().map(key -> ticket(actor, row, key)).toList();
        var data = redis.opsForValue().multiGet(tickets);
        if (data == null || data.size() != keys.size() || data.stream().anyMatch(Objects::isNull)) {
            throw BizException.stateConflict("凭证归属或账款版本不匹配，或凭证已过期，请重新上传");
        }
        return data.stream().map(value -> json.readValue(value, LedgerVoucherFile.class)).toList();
    }

    private static String ticket(Actor actor, LedgerBalance row, String key) {
        try {
            var hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return "rigour:mall:finance:voucher:" + actor.access().id() + ":"
                    + (row.orderNo() == null ? "payment:" : "receipt:") + row.id() + ":" + row.version()
                    + ":" + HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("无法计算凭证摘要", impossible);
        }
    }
}
