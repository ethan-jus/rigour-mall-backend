package com.rigour.mall.support.api;

import java.util.List;

/** 客服知识库的公开契约。小程序查询只读取已启用的内容。 */
public interface FaqDirectory {
    record Faq(String id, String question, String answer, String category, boolean enabled, long version) {}
    record PublishedFaq(String question, String answer, String category) {}

    List<Faq> forStaff();
    List<PublishedFaq> published();
    Faq create(String question, String answer, String category);
    boolean setEnabled(String id, long expectedVersion, boolean enabled);
}
