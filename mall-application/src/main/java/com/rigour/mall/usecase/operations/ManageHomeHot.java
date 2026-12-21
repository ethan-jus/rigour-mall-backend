package com.rigour.mall.usecase.operations;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.operations.api.HomeHot;
import com.rigour.mall.operations.api.HomeHot.Draft;
import com.rigour.mall.operations.api.HomeHot.Mode;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ManageHomeHot {
    private final HomeHot hot;
    private final HomeHotReads reads;
    private final StaffPlatform staff;
    private final IdGenerator ids;

    public ManageHomeHot(HomeHot hot, HomeHotReads reads, StaffPlatform staff, IdGenerator ids) {
        this.hot = hot;
        this.reads = reads;
        this.staff = staff;
        this.ids = ids;
    }

    @Transactional
    public void mode(Actor actor, long version, Mode mode) {
        hot.mode(actor.access().id(), version, mode);
        staff.record(actor, "首页热销", "切换推荐模式",
                mode == Mode.AUTO ? "按成交订单数推荐" : "手动配置热销商品", true);
    }

    @Transactional
    public void threshold(Actor actor, String saleProductNo, Long version, int threshold) {
        if (threshold < 0 || threshold > 1_000_000_000) {
            throw new HomeFieldError("threshold", "阈值须为 0 至 1000000000 的整数");
        }
        if (!reads.isBuyable(saleProductNo)) {
            throw new HomeFieldError("saleProductNo", "请选择公开可买的在售商品");
        }
        hot.saveThreshold(actor.access().id(), ids.nextId(), saleProductNo, version, threshold);
        staff.record(actor, "首页热销", "设置订单数阈值", saleProductNo + " > " + threshold, true);
    }

    @Transactional
    public String create(Actor actor, String key, Draft draft) {
        long staffId = actor.access().id();
        hot.checkCreate(staffId, key);
        reads.validate(draft);
        reads.requireBuyable(draft.saleProductNo());
        long id = ids.nextId();
        hot.create(staffId, id, key, draft);
        audit(actor, "新增手动热销", id, draft.saleProductNo());
        return Long.toString(id);
    }

    @Transactional
    public void edit(Actor actor, long id, long version, Draft draft) {
        var row = hot.getManual(id);
        row.requireEditable(version);
        reads.validate(draft);
        reads.requireBuyable(draft.saleProductNo());
        hot.edit(actor.access().id(), id, version, draft);
        audit(actor, "编辑手动热销", id, draft.saleProductNo());
    }

    @Transactional
    public void visibility(Actor actor, long id, long version, boolean enabled) {
        var row = hot.getManual(id);
        row.checkVersion(version);
        if (enabled) {
            reads.validate(row.draft());
            var cards = reads.cards();
            var card = cards.get(row.saleProductNo());
            if (card == null) {
                throw BizException.stateConflict("商品已失效或已下架，请编辑后重新选择");
            }
            hot.lockSettings();
            for (var other : hot.overlappingManual(id, row.startAt(), row.endAt())) {
                if (Objects.equals(other.rowNo(), row.rowNo()) && Objects.equals(other.position(), row.position())) {
                    throw BizException.stateConflict("该排号和位置已有重叠生效排期");
                }
                if (other.saleProductNo().equals(row.saleProductNo())) {
                    throw BizException.stateConflict("相同商品已有重叠生效排期");
                }
                var otherCard = cards.get(other.saleProductNo());
                String otherCode = otherCard == null ? reads.productCode(other.saleProductNo())
                        : otherCard.productCode();
                if (card.productCode().equals(otherCode)) {
                    throw BizException.stateConflict("相同商品已有重叠生效排期");
                }
            }
        }
        hot.visibility(actor.access().id(), row, enabled);
        audit(actor, enabled ? "生效手动热销" : "下线手动热销", id, row.saleProductNo());
    }

    @Transactional
    public void delete(Actor actor, long id, long version) {
        var old = hot.delete(actor.access().id(), id, version);
        audit(actor, "删除手动热销", id, old.saleProductNo());
    }

    private void audit(Actor actor, String action, long id, String saleProductNo) {
        staff.record(actor, "首页热销", action, id + " · " + saleProductNo, true);
    }
}
