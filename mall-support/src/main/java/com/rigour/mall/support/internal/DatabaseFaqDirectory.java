package com.rigour.mall.support.internal;

import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.support.api.FaqDirectory;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseFaqDirectory implements FaqDirectory {
    private static final Set<String> CATEGORIES =
            Set.of("订单与支付", "物流与发货", "售后问题", "发票问题", "俱乐部等级", "其他问题");

    private final FaqMapper mapper;
    private final IdGenerator idGenerator;

    DatabaseFaqDirectory(FaqMapper mapper, IdGenerator idGenerator) {
        this.mapper = mapper;
        this.idGenerator = idGenerator;
    }

    @Override
    public List<Faq> forStaff() {
        return mapper.selectForStaff().stream().map(DatabaseFaqDirectory::view).toList();
    }

    @Override
    public List<PublishedFaq> published() {
        return mapper.selectPublished().stream()
                .map(row -> new PublishedFaq(row.question(), row.answer(), row.category()))
                .toList();
    }

    @Override
    @Transactional
    public Faq create(String question, String answer, String category) {
        if (!CATEGORIES.contains(category)) {
            throw new IllegalArgumentException("无效的问题分类");
        }
        long id = idGenerator.nextId();
        var row = new FaqRow(id, "NORMAL", category, question.strip(), answer.strip(), 0, true, false, 1L);
        mapper.insert(row);
        return view(row);
    }

    @Override
    @Transactional
    public boolean setEnabled(long id, long expectedVersion, boolean enabled) {
        return mapper.updateEnabledByVersion(id, expectedVersion, enabled) == 1;
    }

    private static Faq view(FaqRow row) {
        return new Faq(row.id(), row.question(), row.answer(), row.category(), row.enabled(), row.version());
    }
}
