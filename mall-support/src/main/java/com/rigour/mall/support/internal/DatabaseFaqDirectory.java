package com.rigour.mall.support.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.rigour.mall.support.api.FaqDirectory;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseFaqDirectory implements FaqDirectory {
    private static final Set<String> CATEGORIES =
            Set.of("订单与支付", "物流与发货", "售后问题", "发票问题", "俱乐部等级", "其他问题");

    private final FaqMapper mapper;

    DatabaseFaqDirectory(FaqMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<Faq> forStaff() {
        return mapper.selectList(Wrappers.<FaqRow>query().orderByAsc("created_at", "id"))
                .stream().map(DatabaseFaqDirectory::view).toList();
    }

    @Override
    public List<PublishedFaq> published() {
        return mapper.selectList(Wrappers.<FaqRow>query().eq("enabled", true).orderByAsc("created_at", "id"))
                .stream().map(row -> new PublishedFaq(row.question(), row.answer(), row.category())).toList();
    }

    @Override
    @Transactional
    public Faq create(String question, String answer, String category) {
        if (!CATEGORIES.contains(category)) {
            throw new IllegalArgumentException("无效的问题分类");
        }
        var row = new FaqRow(UUID.randomUUID().toString(), question.strip(), answer.strip(), category, true, 1);
        mapper.insert(row);
        return view(row);
    }

    @Override
    @Transactional
    public boolean setEnabled(String id, long expectedVersion, boolean enabled) {
        return mapper.update(Wrappers.<FaqRow>update()
                .eq("id", id).eq("version", expectedVersion)
                .set("enabled", enabled).set("version", expectedVersion + 1)) == 1;
    }

    private static Faq view(FaqRow row) {
        return new Faq(row.id(), row.question(), row.answer(), row.category(), row.enabled(), row.version());
    }
}
