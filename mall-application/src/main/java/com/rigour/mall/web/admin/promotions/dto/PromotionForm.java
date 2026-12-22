package com.rigour.mall.web.admin.promotions.dto;

import com.rigour.mall.catalog.api.SaleError;
import com.rigour.mall.web.BusinessForm;
import java.util.Locale;
import java.util.Set;

/** 买赠由管理端手动控制。保留旧版扩展字段，但不能静默接受定时要求。 */
public abstract class PromotionForm extends BusinessForm {
    private static final Set<String> PERIOD_FIELDS = Set.of(
            "validfrom", "validto", "starttime", "endtime", "startat", "endat",
            "startsat", "endsat", "startdate", "enddate", "effectivefrom", "effectiveto", "expiresat");

    private String assignedField;

    @Override
    protected final boolean acceptsExtra(String name) {
        if (assignedField == null && ("id".equals(name) || "ruleNo".equals(name))) {
            assignedField = name;
        }
        return !PERIOD_FIELDS.contains(name.replace("_", "").replace("-", "").toLowerCase(Locale.ROOT));
    }

    public final void checkNewRule(SaleError numberError) {
        checkManualControl();
        if (assignedField != null) throw numberError.field(assignedField);
    }

    public final void checkManualControl() {
        checkFields(SaleError.PROMOTION_MANUAL_ONLY);
    }
}
