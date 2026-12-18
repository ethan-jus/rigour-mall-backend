package com.rigour.mall.support.api;

import java.util.List;

/** 客服知识库的公开契约。小程序查询只读取已启用的内容。 */
public interface FaqDirectory {
    record Faq(long id, String question, String answer, String category, boolean enabled,
               boolean shortcut, long version) {}
    record Draft(String question, String answer, String category, boolean enabled, boolean shortcut) {}
    record PublishedFaq(String question, String answer, String category) {}

    List<Faq> forStaff();
    List<PublishedFaq> published(boolean shortcutOnly);
    Faq create(Draft draft, long operatorId);
    Faq edit(long id, long expectedVersion, Draft draft, boolean mayChangeVisibility, long operatorId);
    void setEnabled(long id, long expectedVersion, boolean enabled, long operatorId);
    void delete(long id, long expectedVersion, long operatorId);
}
