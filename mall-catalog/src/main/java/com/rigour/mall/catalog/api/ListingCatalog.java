package com.rigour.mall.catalog.api;

import com.rigour.mall.catalog.api.dto.Actions;
import com.rigour.mall.catalog.api.dto.Category;
import com.rigour.mall.catalog.api.dto.Edit;
import com.rigour.mall.catalog.api.dto.Filters;
import com.rigour.mall.catalog.api.dto.Listing;
import com.rigour.mall.catalog.api.dto.ListingImportDraft;
import com.rigour.mall.catalog.api.dto.ListingImportPatch;
import com.rigour.mall.catalog.api.dto.ListingImportSkuResolution;
import com.rigour.mall.catalog.api.dto.ListingPage;
import com.rigour.mall.catalog.api.dto.Mutation;
import com.rigour.mall.catalog.api.dto.Product;
import com.rigour.mall.catalog.api.dto.MiniProductDetail;
import com.rigour.mall.catalog.api.dto.ProductSearch;
import com.rigour.mall.catalog.api.dto.Saved;
import com.rigour.mall.catalog.api.dto.SkuOption;
import com.rigour.mall.catalog.api.dto.StatusChange;
import com.rigour.mall.catalog.api.enums.ListingDuplicateStrategy;
import com.rigour.mall.catalog.api.enums.ListingImportMode;
import com.rigour.mall.catalog.api.enums.ListingImportRowAction;
import com.rigour.mall.catalog.api.enums.ListingStatus;
import com.rigour.mall.foundation.PageResponse;
import java.math.BigDecimal;
import java.util.List;
import java.util.function.Consumer;
import java.util.Map;

/** 读写小程序渠道在售货架，商品主档由商品库维护。 */
public interface ListingCatalog {
    /** 取后台在售分页和全渠道统计。 */
    ListingPage list(Filters filters, Actions actions);

    /** 取后台在售详情，记录不存在时返回业务 404。 */
    Listing detail(String saleProductNo, Actions actions);

    /** 新增货架及有序图集，渠道内禁止重复绑定 SKU。 */
    Mutation<Saved> create(long staffId, Edit edit, String requestKey);

    /**
     * 编辑货架及可选目标状态，校验权限、原版本和状态前置条件，仅从未发布且未被引用的草稿可变更 SKU。
     *
     * @param staffId 当前操作人的员工 ID。
     * @param saleProductNo 要修改的在售商品编号。
     * @param version 请求所依据的货架版本。
     * @param edit 货架本次提交的资料及有序图集。
     * @param mayChangeStatus 当前操作人是否有状态变更权限。
     * @param requestKey 对同一次编辑的重试保持不变的幂等键。
     * @param verifyNewImageKey 校验未在本货架当前图集中出现的对象键，完成过的请求重放时不调用。
     * @return 保存后的货架编号、版本及是否为重放。
     */
    Mutation<Saved> update(long staffId, String saleProductNo, long version, Edit edit, boolean mayChangeStatus,
                           String requestKey, Consumer<String> verifyNewImageKey);

    /** 发布、取消发布或停售，验证版本及当前有效主档。 */
    Mutation<StatusChange> changeStatus(
            long staffId, String saleProductNo, long version, ListingStatus target, Actions actions,
            String requestKey);

    /** 以版本条件删除未发布草稿和图集，并保存幂等结果。 */
    Mutation<Saved> delete(long staffId, String saleProductNo, long version, String requestKey);

    /** 在批量导入事务中占位请求键，已执行的相同请求返回首次结果。 */
    String reserveImport(long staffId, String requestKey, String requestHash);

    /** 批量导入事务结束前保存可重放的结果。 */
    void completeImport(long staffId, String requestKey, String resultJson);

    /** 在行级保存点处理一行。仅真正创建货架时分配主键和编号，失败时仅回滚该行。 */
    ListingImportRowAction importRow(long staffId, ListingImportDraft draft, ListingImportMode mode,
                                     ListingDuplicateStrategy duplicateStrategy, boolean publishAllowed);

    /** 批量解析准确 SKU 编码或商品主档名称，无有效候选的输入不返回。 */
    Map<String, ListingImportSkuResolution> resolveImportSkus(List<String> productReferences);

    /** 十列模板按匹配快照新增草稿或覆盖已有货架。状态越权、发布条件不满足或版本冲突只回滚本行。 */
    ListingImportRowAction importPrototypeRow(long staffId, ListingImportSkuResolution match, ListingImportPatch patch,
                                              Actions actions);

    /** 从有效商品、品类及 SKU 查找货架或促销候选。促销场景允许选择已经绑定货架的 SKU。 */
    PageResponse<SkuOption> skuOptions(
            String keyword, String saleProductNo, boolean includeBoundSkus, int page, int size);

    /** 返回可用于后台列表筛选的品类。 */
    List<Category> categoryOptions(boolean enabledOnly);

    /** 返回至少有一个当前有效在售 SKU 的启用品类。 */
    List<Category> publishedCategories();

    /** 公开目录中当前可购买的货架，不含图集、价格或后台资料。 */
    record PublishedListing(String categoryCode, String saleProductNo, String productName) {}

    /** 批量核对货架。空集合返回空列表，失效编号不返回，调用方仍须逐个核对品类归属。 */
    List<PublishedListing> buyableListings(List<String> saleProductNos);

    /** 首页热销卡片：公开可买货架的品类、商品、封面对象键与售卖单位标价。 */
    record HotCard(String saleProductNo, String productCode, String categoryCode, String categoryName,
                   String productName, String coverFileKey, BigDecimal priceFrom) {}

    /** 全部公开可买货架，按品类与货架顺序；供首页热销阈值配置与公开推荐读取。 */
    List<HotCard> buyableCards();

    /** 货架对应的商品编码，不要求当前可买或已发布；货架不存在时返回 null。 */
    String productCode(String saleProductNo);

    /** 在指定公开品类内按名称或在售编号选品，页码或大小非法时返回参数错误。 */
    PageResponse<PublishedListing> buyableOptions(String categoryCode, String keyword, int page, int size);

    /**
     * 只读取有效在售的 SKU。热门排序由库存读模型传入已分页的在售编号，仍需重新校验可见性。
     * 其他排序由目录正常分页，页码或大小越界返回参数错误。
     */
    PageResponse<Product> publishedProducts(ProductSearch search, List<String> stockOrder);

    /** 只对外提供当前有效且在售的货架详情。 */
    MiniProductDetail publishedProduct(String saleProductNo);
}
