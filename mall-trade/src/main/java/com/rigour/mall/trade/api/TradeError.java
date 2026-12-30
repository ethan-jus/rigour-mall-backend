package com.rigour.mall.trade.api;

import com.rigour.mall.foundation.BusinessError;
import com.rigour.mall.foundation.ErrorCode;

/** 交易业务原因。编号独立于枚举顺序，HTTP 状态和原有 code 由 ErrorCode 决定。 */
public enum TradeError implements BusinessError {
    // 订单提交、产品校验和购物车扣减
    ORDER_AMOUNTS_MISMATCH("71000001", ErrorCode.STATE_CONFLICT, "商品数量、折扣分摊或订单应付金额不一致，请重新预结算"),
    MEMBER_ORDER_STALE("71000002", ErrorCode.STATE_CONFLICT, "订单状态已更新，请刷新后重试"),
    PRODUCT_CODE_INVALID("71000003", ErrorCode.INVALID_PARAMETER, "请使用有效的商品主档编码"),
    PRODUCT_PENDING_CASH_ORDERS("71000004", ErrorCode.STATE_CONFLICT, "该商品存在待支付的现金订单，暂不能停用"),
    ORDER_APPROVAL_INVALID("71000005", ErrorCode.ORDER_APPROVAL_TOKEN_INVALID, "负责人验证已失效或不适用于本次订单，请重新验证"),
    CART_CHANGED("71000006", ErrorCode.STATE_CONFLICT, "购物车商品、勾选状态或数量已变化，请重新结算"),
    SETTLEMENT_MISMATCH("71000008", ErrorCode.STATE_CONFLICT, "订单编号、账期和结算方式不匹配，请重新预结算"),
    SIGNED_CONTRACT_MISMATCH("71000009", ErrorCode.STATE_CONFLICT, "本次账期合同未签署或与订单不一致，请重新确认并签署"),

    // 签收、订单版本和负责人验证
    ACCEPTANCE_ORDER_MISSING("71000010", ErrorCode.STATE_CONFLICT, "订单不存在或已删除"),
    ACCEPTANCE_BUYER_REQUIRED("71000012", ErrorCode.FORBIDDEN, "仅允许下单人本人确认签收"),
    ACCEPTANCE_BEFORE_SHIPMENT("71000013", ErrorCode.STATE_CONFLICT, "批次未发货或签收时间早于出库"),
    ACCEPTANCE_NOT_ALLOWED("71000014", ErrorCode.STATE_CONFLICT, "订单当前状态不允许签收"),
    RECEIPT_REGISTRATION_FAILED("71000015", ErrorCode.STATE_CONFLICT, "签收回执登记失败"),
    ACCEPTED_QUANTITY_MISMATCH("71000016", ErrorCode.STATE_CONFLICT, "签收数量与交易实发数量不符"),
    FULFILLMENT_QUANTITY_INVALID("71000017", ErrorCode.STATE_CONFLICT, "订单出库或签收数量异常"),
    ACCEPTANCE_LINE_MISSING("71000018", ErrorCode.STATE_CONFLICT, "本批对应的订单来源行缺失或已删除"),
    ACCEPTANCE_STALE("71000019", ErrorCode.STATE_CONFLICT, "订单签收状态已变化"),
    ACCEPTANCE_LINES_INCOMPLETE("71000020", ErrorCode.STATE_CONFLICT, "须逐行回传本批全部实发来源行"),
    ACCEPTANCE_LINE_MISMATCH("71000021", ErrorCode.STATE_CONFLICT, "来源行或签收数量与本批出库不符"),
    RECEIPT_REUSED("71000022", ErrorCode.IDEMPOTENCY_KEY_REUSED, "配送批次或回执编号已使用，不能修改最终签收结果"),
    ACCEPTANCE_REQUEST_INVALID("71000023", ErrorCode.INVALID_PARAMETER, "订单、批次、回执、签收时间、方式及明细必须有效"),
    ACCEPTANCE_ACTOR_INVALID("71000024", ErrorCode.INVALID_PARAMETER, "客户、员工须有确认人，物流回执不得冒用人员身份"),
    ACCEPTANCE_PROOF_INVALID("71000025", ErrorCode.INVALID_PARAMETER, "线下确认须上传凭证，凭证只接收不重复的私桶文件键"),
    ACCEPTANCE_QUANTITY_INVALID("71000026", ErrorCode.INVALID_PARAMETER, "签收来源行无效或数量为负"),
    ACCEPTANCE_LINE_DUPLICATE("71000027", ErrorCode.INVALID_PARAMETER, "签收来源行重复"),
    ORDER_VERSION_CHANGED("71000028", ErrorCode.VERSION_CONFLICT, "订单已变化，请刷新后重试"),
    ORDER_ITEM_VERSION_CHANGED("71000029", ErrorCode.VERSION_CONFLICT, "订单明细已变化，请刷新后重试"),
    EXPIRY_PAYMENT_CHANGED("71000030", ErrorCode.VERSION_CONFLICT, "订单付款状态已变化，不能超时关闭"),
    RELEASE_STATE_CHANGED("71000032", ErrorCode.STATE_CONFLICT, "订单放行状态、时间或报价已变更"),
    APPROVAL_REFERENCE_INVALID("71000033", ErrorCode.STATE_CONFLICT, "下单验证编号无效，请重新获取验证码"),
    APPROVAL_QUOTE_EXPIRED("71000034", ErrorCode.STATE_CONFLICT, "报价已失效或已提交，请先核对原订单"),
    APPROVAL_EXPIRED("71000035", ErrorCode.ORDER_APPROVAL_TOKEN_INVALID, "本次验证已失效，请重新获取验证码"),
    APPROVAL_CODE_INVALID("71000036", ErrorCode.ORDER_APPROVAL_TOKEN_INVALID, "验证码错误或已失效，请使用最新短信验证码"),
    APPROVAL_SCOPE_MISMATCH("71000037", ErrorCode.ORDER_APPROVAL_TOKEN_INVALID, "负责人验证已失效或不适用于本次报价，请重新验证"),

    // 出库和配送批次
    SHIPMENT_ORDER_MISSING("71000038", ErrorCode.STATE_CONFLICT, "配送批次对应订单不存在或已删除"),
    SHIPMENT_REUSED("71000039", ErrorCode.IDEMPOTENCY_KEY_REUSED, "配送批次已使用，请核对原订单、时间、员工与明细"),
    SHIPMENT_NOT_ALLOWED("71000040", ErrorCode.STATE_CONFLICT, "当前订单状态不允许出库"),
    WAREHOUSE_NOT_ACCEPTED("71000041", ErrorCode.STATE_CONFLICT, "仓储尚未确认接单，请待接单完成后重试出库"),
    DELIVERY_MISMATCH("71000042", ErrorCode.STATE_CONFLICT, "缺少有效的客户配送单，或配送单与履约任务的订单、发货仓不一致"),
    SHIPMENT_ORIGIN_CHANGED("71000043", ErrorCode.IDEMPOTENCY_KEY_REUSED, "配送批次对应的任务或发货仓与首次回执不同"),
    SHIPMENT_ITEM_INVALID("71000044", ErrorCode.STATE_CONFLICT, "实购行不属于当前订单、已删除或超过可发数量"),
    SHIPMENT_GIFT_INVALID("71000045", ErrorCode.STATE_CONFLICT, "赠品行不属于当前订单、已删除或超过可发数量"),
    SHIPMENT_VERSION_CHANGED("71000046", ErrorCode.VERSION_CONFLICT, "订单状态已变化，请刷新后核对出库结果"),
    SHIPMENT_REQUEST_INVALID("71000047", ErrorCode.INVALID_PARAMETER, "订单号、配送批次号、出库员工、出库时间和实发明细必须有效"),
    SHIPMENT_LINE_INVALID("71000048", ErrorCode.INVALID_PARAMETER, "出库明细须为有效的实购或赠品行，实发数量必须为正数"),
    SHIPMENT_LINE_DUPLICATE("71000049", ErrorCode.INVALID_PARAMETER, "同批配送的相同来源行请先汇总实发数量"),

    // 后台权限、付款前校验和合同模板
    ADMIN_REQUEST_KEY_INVALID("71000050", ErrorCode.INVALID_PARAMETER, "提交请求号无效，请刷新页面后重新提交"),
    ADMIN_REQUEST_KEY_REUSED("71000051", ErrorCode.IDEMPOTENCY_KEY_REUSED, "该请求号已用于不同操作内容，请刷新并核对原操作结果"),
    ADMIN_ORDER_PERMISSION_REQUIRED("71000052", ErrorCode.FORBIDDEN, "缺少此后台订单操作的全局权限"),
    PRICING_VERSION_INVALID("71000053", ErrorCode.INVALID_PARAMETER, "请重新确认订单报价版本"),
    MEMBER_UNAVAILABLE("71000054", ErrorCode.FORBIDDEN, "会员信息不可用，请重新登录"),
    ORDER_INVISIBLE("71000055", ErrorCode.NOT_FOUND, "订单不存在或不可见"),
    PAYMENT_NOT_ALLOWED("71000056", ErrorCode.STATE_CONFLICT, "仅本人待支付的现金订单可发起付款"),
    PAYMENT_PRICE_CHANGED("71000057", ErrorCode.STATE_CONFLICT, "订单报价已变更或金额异常，请刷新后重新确认"),
    PAYMENT_LEDGER_MISMATCH("71000058", ErrorCode.STATE_CONFLICT, "订单与应收状态或金额不符，请核对账款"),
    PAYMENT_LINKED_RECORDS("71000059", ErrorCode.STATE_CONFLICT, "订单已有关联业务，请先核对付款或履约进度"),
    PAYMENT_DEADLINE_PASSED("71000060", ErrorCode.STATE_CONFLICT, "付款期限已过或缺失，请刷新订单"),
    PAYMENT_ITEMS_INVALID("71000061", ErrorCode.STATE_CONFLICT, "订单实购明细异常，请核对商品和发货记录"),
    PAYMENT_PRODUCT_UNAVAILABLE("71000062", ErrorCode.STATE_CONFLICT, "订单商品已停售或暂不可售，请重新核对"),
    SEAL_READ_FAILED("71000063", ErrorCode.INVALID_PARAMETER, "无法读取电子章，请重新选择"),
    SEAL_IMAGE_INVALID("71000064", ErrorCode.INVALID_IMAGE, "电子章图片无效，请重新上传完整的 PNG 图片"),
    SEAL_PNG_REQUIRED("71000065", ErrorCode.INVALID_PARAMETER, "电子章仅支持 PNG 图片"),
    SEAL_PIXEL_LIMIT("71000066", ErrorCode.INVALID_PARAMETER, "电子章像素总数不能超过 16777216，请降低分辨率后重新上传"),
    SEAL_PNG_CORRUPTED("71000067", ErrorCode.INVALID_PARAMETER, "电子章 PNG 图片损坏，请重新选择"),
    TEMPLATE_DRAFT_REQUIRED("71000068", ErrorCode.STATE_CONFLICT, "请先确认当前模板的待生效版本"),
    TEMPLATE_VARIABLES_UNAVAILABLE("71000069", ErrorCode.INVALID_PARAMETER, "新单签署前无法确定%s，请调整正文后重新确认"),
    TEMPLATE_HISTORY_READ_ONLY("71000070", ErrorCode.STATE_CONFLICT, "历史账期对应的合同模板只可查阅"),
    TEMPLATE_VERSION_CHANGED("71000071", ErrorCode.VERSION_CONFLICT, "合同配置已更新，请刷新后确认"),

    // 折扣规则、订单调价与查询
    RULE_PROVINCE_INVALID("71000072", ErrorCode.INVALID_PARAMETER, "所选省份不存在或已停用，请重新选择生效地区"),
    RULE_CITY_INVALID("71000073", ErrorCode.INVALID_PARAMETER, "所选城市不可用或不属于已选省份，请重新选择生效地区"),
    ORDER_VERSION_INVALID("71000074", ErrorCode.INVALID_PARAMETER, "订单版本号无效，请刷新订单后重试"),
    ORDER_DELETE_NOT_ALLOWED("71000075", ErrorCode.STATE_CONFLICT, "仅未成交且没有关联业务记录的现金订单可以删除"),
    RESTORE_DISCOUNT_ARGUMENTS("71000076", ErrorCode.INVALID_PARAMETER, "恢复原折扣时请省略手动折扣及规则"),
    RESTORE_DISCOUNT_BLOCKED("71000077", ErrorCode.STATE_CONFLICT, "当前订单无法恢复原折扣，请核对订单状态和调价记录"),
    SALES_RULE_REQUIRED("71000078", ErrorCode.INVALID_PARAMETER, "请选择授权的销售折扣规则"),
    SALES_DISCOUNT_BLOCKED("71000079", ErrorCode.STATE_CONFLICT, "销售折扣不可用"),
    SALES_DISCOUNT_UNAVAILABLE("71000080", ErrorCode.STATE_CONFLICT, "所选规则或折扣不适用，请刷新订单后从可用档位中选择折扣"),
    ORIGINAL_PRICE_INVALID("71000081", ErrorCode.STATE_CONFLICT, "原始报价金额异常，无法调价，请核对订单金额和运费"),
    DISCOUNT_ALLOCATION_FAILED("71000082", ErrorCode.STATE_CONFLICT, "订单商品原价无法核对，不能分摊销售折扣"),
    ORDER_NOT_FOUND("71000083", ErrorCode.NOT_FOUND, "订单不存在"),
    ORDER_NUMBER_INVALID("71000086", ErrorCode.INVALID_PARAMETER, "订单编号无效，请从订单列表重新选择"),
    ORDER_KEYWORD_TOO_LONG("71000087", ErrorCode.INVALID_PARAMETER, "订单查询关键词不能超过 100 个字符"),
    ORDER_NUMBER_FORMAT_INVALID("71000088", ErrorCode.INVALID_PARAMETER, "订单编号格式不正确，请核对后重试"),
    AFTERSALE_NUMBER_INVALID("71000089", ErrorCode.INVALID_PARAMETER, "售后单号格式不正确，请核对后重试"),
    AFTERSALE_NOT_FOUND("71000091", ErrorCode.NOT_FOUND, "该订单没有这个售后单"),
    ORDER_LIST_FORBIDDEN("71000092", ErrorCode.FORBIDDEN, "缺少订单列表全局数据权限"),
    ORDER_OPERATION_FORBIDDEN("71000093", ErrorCode.FORBIDDEN, "缺少订单全局访问或当前操作权限"),

    // 本人订单、合同与收货
    MEMBER_ORDER_KEYWORD_TOO_LONG("71000095", ErrorCode.INVALID_PARAMETER, "订单号关键字不能超过 100 个字符"),
    PAYMENT_RECORD_CHANGED("71000096", ErrorCode.STATE_CONFLICT, "支付记录已变化，请刷新订单列表"),
    CLUB_CODE_INVALID("71000097", ErrorCode.INVALID_PARAMETER, "俱乐部编码不能为空且不能超过 64 个字符"),
    STORE_ACCESS_FORBIDDEN("71000098", ErrorCode.FORBIDDEN, "只能查看当前负责的门店订单"),
    ORDER_STATE_CHANGED("71000100", ErrorCode.STATE_CONFLICT, "订单已变更，请刷新后重试"),
    REFUND_UNAVAILABLE("71000101", ErrorCode.STATE_CONFLICT, "原路退款服务暂不可用，订单未取消"),
    PAID_CANCELLATION_BLOCKED("71000102", ErrorCode.STATE_CONFLICT, "请核对原支付、开票、售后及仓储状态，已出库不可整单取消"),
    CASH_CANCELLATION_BLOCKED("71000103", ErrorCode.STATE_CONFLICT, "该现金订单已发起支付或履约，不能直接取消"),
    SHIPMENT_REMINDER_NOT_ALLOWED("71000104", ErrorCode.STATE_CONFLICT, "仅待出库或部分出库的订单可以提醒发货"),
    WAREHOUSE_STOP_UNCONFIRMED("71000105", ErrorCode.STATE_CONFLICT, "仓储未确认停发，取消未生效"),
    BUYER_UNAVAILABLE("71000107", ErrorCode.FORBIDDEN, "会员信息不可用，请重新登录或联系客服"),
    CONTRACT_PHONE_REQUIRED("71000108", ErrorCode.FORBIDDEN, "请登录并完成会员手机号核验后查看本人合同"),
    CONTRACT_TERMS_MISMATCH("71000109", ErrorCode.STATE_CONFLICT, "订单与合同的成交金额或账期天数不一致，请联系运营核对"),
    CONTRACT_INVISIBLE("71000110", ErrorCode.NOT_FOUND, "订单合同不存在或无权查看"),
    RECEIPT_REQUEST_INVALID("71000111", ErrorCode.INVALID_PARAMETER, "订单版本或配送批次号无效"),
    RECEIPT_QUANTITY_INVALID("71000112", ErrorCode.INVALID_PARAMETER, "请核对本人实签件数，拒收或短收请先处理配送差异"),
    RECEIPT_ORDER_CHANGED("71000115", ErrorCode.STATE_CONFLICT, "订单状态已变更，请刷新后重试"),
    RECEIPT_BATCH_MISSING("71000116", ErrorCode.STATE_CONFLICT, "未找到本单的有效发货批次"),
    RECEIPT_BATCH_INELIGIBLE("71000117", ErrorCode.STATE_CONFLICT, "当前配送批次不可签收"),
    RECEIPT_BATCH_MISMATCH("71000118", ErrorCode.STATE_CONFLICT, "本批已登记签收或实发明细不符，请刷新核对"),
    RECEIPT_LINES_REQUIRED("71000119", ErrorCode.INVALID_PARAMETER, "请逐行确认本批商品和赠品"),
    RECEIPT_LINES_MISMATCH("71000120", ErrorCode.INVALID_PARAMETER, "本批实签明细与实发不一致，拒收或短收请先处理配送差异"),
    RECEIPT_ALREADY_RECORDED("71000121", ErrorCode.STATE_CONFLICT, "本批已登记签收"),

    // 分仓、放行与履约回写
    DISPATCH_DATA_INCOMPLETE("71000122", ErrorCode.STATE_CONFLICT, "订单成交明细、数量或默认发货仓不完整"),
    WAREHOUSE_ASSIGNMENT_LOCKED("71000123", ErrorCode.STATE_CONFLICT, "订单已有仓储记录，不能补改原发货仓"),
    DISPATCH_ADDRESS_MISSING("71000124", ErrorCode.STATE_CONFLICT, "待分仓订单缺少收货地址快照"),
    DISPATCH_ITEMS_CHANGED("71000125", ErrorCode.STATE_CONFLICT, "待分配的订单明细已变化，请重新核对"),
    WAREHOUSE_RESPONSE_MISMATCH("71000126", ErrorCode.STATE_CONFLICT, "仓库接单结果的订单、明细、分仓、数量或阶段不符"),
    RELEASE_REFERENCE_INVALID("71000127", ErrorCode.INVALID_PARAMETER, "放行须提供有效订单号和支付流水号或签约合同号"),
    RELEASE_ORDER_MISSING("71000128", ErrorCode.NOT_FOUND, "订单不存在或已删除"),
    RELEASE_PAYMENT_MISMATCH("71000129", ErrorCode.STATE_CONFLICT, "订单编号或支付方式不符"),
    RELEASE_NOT_ALLOWED("71000130", ErrorCode.STATE_CONFLICT, "订单状态或报价不满足放行条件"),
    RECEIPT_NOT_UNIQUE("71000131", ErrorCode.STATE_CONFLICT, "找不到唯一的已到账流水"),
    WECHAT_TRANSACTION_NOT_UNIQUE("71000132", ErrorCode.STATE_CONFLICT, "找不到唯一匹配的有效微信支付流水"),
    CREDIT_ORDER_INCOMPLETE("71000133", ErrorCode.STATE_CONFLICT, "订单缺少俱乐部或成交账期"),
    CREDIT_LEDGER_MISMATCH("71000134", ErrorCode.STATE_CONFLICT, "账期应收与订单或冻结到期日不符"),
    CREDIT_CONTRACT_MISMATCH("71000135", ErrorCode.STATE_CONFLICT, "本人签署合同的原件、金额或账期不匹配"),
    CREDIT_RESERVATION_MISSING("71000136", ErrorCode.STATE_CONFLICT, "该订单未在有效俱乐部账户足额预占授信"),
    CREDIT_SIGNING_TIME_INVALID("71000137", ErrorCode.STATE_CONFLICT, "本单签署已跨日或时间不一致，请重新确认"),
    SHIPMENT_TIME_MISMATCH("71000138", ErrorCode.STATE_CONFLICT, "实发时间与配送批次不一致"),
    DELIVERY_ITEMS_MISSING("71000139", ErrorCode.STATE_CONFLICT, "配送批次缺少有效实发明细"),
    DELIVERY_QUANTITY_INVALID("71000140", ErrorCode.STATE_CONFLICT, "配送明细实发数量必须为正数"),
    DELIVERY_SOURCE_INVALID("71000141", ErrorCode.STATE_CONFLICT, "配送明细来源行缺失或与实购、赠品类型不一致"),
    DELIVERY_ITEMS_MISMATCH("71000142", ErrorCode.STATE_CONFLICT, "本批来源行或实发数量与配送明细不一致"),
    DELIVERY_ITEMS_INCOMPLETE("71000143", ErrorCode.STATE_CONFLICT, "本批回传未覆盖全部配送明细"),

    // 支付方式、预结算与签署凭证
    NEW_TERM_MUST_BE_DISABLED("71000144", ErrorCode.INVALID_PARAMETER, "新增账期须先停用保存，待合同生效后启用"),
    TERM_CONTRACT_REQUIRED("71000145", ErrorCode.STATE_CONFLICT, "%s缺少生效合同，请先配置合同，再启用或设为默认"),
    QUOTE_EXPIRED("71000146", ErrorCode.QUOTE_CHANGED, "报价已过期，请重新确认订单"),
    QUOTE_LIFETIME_TOO_SHORT("71000147", ErrorCode.QUOTE_CHANGED, "报价剩余不足一分钟，请重新预结算后获取验证码"),
    GOODS_AMOUNT_INVALID("71000148", ErrorCode.INVALID_PARAMETER, "商品总金额超出允许范围，请调整购买数量"),
    PAYABLE_BELOW_CENT("71000149", ErrorCode.STATE_CONFLICT, "优惠后应付金额不足一分，请调整购买数量或联系客服"),
    CASH_DISCOUNT_INVALID("71000150", ErrorCode.STATE_CONFLICT, "现金折扣配置异常，请联系客服核对"),
    PROMOTION_PACK_INVALID("71000151", ErrorCode.STATE_CONFLICT, "促销条件的包装数量异常，请联系客服核对"),
    GIFT_QUANTITY_INVALID("71000152", ErrorCode.STATE_CONFLICT, "赠品数量配置异常，请联系客服核对"),
    QUOTED_OFFER_CHANGED("71000153", ErrorCode.QUOTE_CHANGED, "%s，请重新预结算"),
    ADDRESS_CITY_REQUIRED("71000155", ErrorCode.STATE_CONFLICT, "收货地址缺少城市编码，请重新选择地址"),
    SIGNATURE_REQUIRED("71000156", ErrorCode.INVALID_PARAMETER, "请在签名区完整手写本人姓名"),
    SIGNATURE_FORMAT_INVALID("71000157", ErrorCode.INVALID_PARAMETER, "手签图片格式不符，请重新签名。需使用完整的单帧 PNG，大小不超过 2 MiB，总像素不超过 16,777,216"),
    SEAL_UNREADABLE("71000158", ErrorCode.STATE_CONFLICT, "合同电子章无法读取，请联系管理员"),
    SIGNING_RECEIPT_UNAVAILABLE("71000159", ErrorCode.STATE_CONFLICT, "签约回执暂不可用，请稍后重试或更换支付方式"),
    GIFT_SNAPSHOT_INVALID("71000160", ErrorCode.STATE_CONFLICT, "原赠品活动快照不可读，请复核原成交凭据"),

    // 购物车意向及并发保护
    CART_REQUEST_KEY_INVALID("71000161", ErrorCode.INVALID_PARAMETER, "加购请求号无效，请刷新后重试"),
    CART_ADD_QUANTITY_INVALID("71000162", ErrorCode.INVALID_PARAMETER, "加购数量须在 1 至 1000000 之间"),
    CART_OFFER_CHANGED("71000163", ErrorCode.STATE_CONFLICT, "该规格在售编号已变化，请移除旧商品后重新加购"),
    CART_ADD_REPLAY("71000164", ErrorCode.DUPLICATE_RESOURCE, "请勿重复加购，请刷新购物车确认数量"),
    CART_ADD_EXPIRED("71000165", ErrorCode.STATE_CONFLICT, "加购请求已失效，本次未加购，请刷新购物车后重试"),
    CART_BATCH_SIZE_INVALID("71000166", ErrorCode.INVALID_PARAMETER, "一次可修改 1 至 100 条购物车明细"),
    CART_LINE_DUPLICATE("71000167", ErrorCode.INVALID_PARAMETER, "同一购物车明细不可重复提交"),
    CART_EDIT_REQUIRED("71000168", ErrorCode.INVALID_PARAMETER, "第 %d 条购物车明细请指定购买数量或勾选状态"),
    CART_REVISION_INVALID("71000169", ErrorCode.INVALID_PARAMETER, "购物车版本无效，请刷新后重试"),
    CART_CLEAR_STALE("71000170", ErrorCode.VERSION_CONFLICT, "购物车已变化，请刷新并重新确认要清空的商品"),
    BUYER_REFERENCE_MISSING("71000171", ErrorCode.STATE_CONFLICT, "会员或俱乐部资料不完整，请联系管理员补全编号"),
    CART_ITEM_NOT_FOUND("71000172", ErrorCode.NOT_FOUND, "未找到当前购物车明细，请刷新购物车后重试"),
    CART_VERSION_CHANGED("71000173", ErrorCode.VERSION_CONFLICT, "购物车已变化，请刷新后重试"),
    CART_SKU_UNAVAILABLE("71000174", ErrorCode.STATE_CONFLICT, "商品已停售或规格已变化，请重新选择商品"),
    CART_PACK_CHANGED("71000175", ErrorCode.STATE_CONFLICT, "箱规已变化，请重新选择购买数量"),
    CART_QUANTITY_INVALID("71000176", ErrorCode.INVALID_PARAMETER, "同一规格的购买总数须在 1 至 1000000 之间，请调整购买数量"),
    CART_QUANTITY_UNSETTLEABLE("71000177", ErrorCode.STATE_CONFLICT, "购买数量超出可结算范围，请调整数量后重试"),

    // 提交、授信与合同
    CHECKOUT_CONTRACT_CHANGED("71000178", ErrorCode.STATE_CONFLICT, "账期合同已变更，请重新选择支付方式"),
    CASH_APPROVAL_NOT_NEEDED("71000179", ErrorCode.INVALID_PARAMETER, "现金下单无需负责人验证，请直接提交报价"),
    APPROVAL_QUOTE_SUBMITTED("71000180", ErrorCode.STATE_CONFLICT, "本次报价已提交，请查看原订单"),
    MEMBER_SESSION_CHANGED("71000181", ErrorCode.UNAUTHENTICATED, "会员状态已变化，请重新登录"),
    SUBMISSION_RESULT_MISSING("71000182", ErrorCode.NOT_FOUND, "暂未查到提交结果，请用原请求号稍后再查，切勿重复下单"),
    CHECKOUT_QUOTE_REQUIRED("71000183", ErrorCode.STATE_CONFLICT, "请重新预结算并确认合同"),
    SIGNING_BLOCKED("71000184", ErrorCode.STATE_CONFLICT, "当前不可签署合同"),
    SIGNING_AGREEMENT_CHANGED("71000185", ErrorCode.STATE_CONFLICT, "合同或签约信息已变化，请重新预结算并签署"),
    CASH_SIGNATURE_FORBIDDEN("71000186", ErrorCode.INVALID_PARAMETER, "现金支付请勿提交账期签名"),
    SUBMISSION_KEY_REUSED("71000187", ErrorCode.IDEMPOTENCY_KEY_REUSED, "该请求号已用于其他下单内容，请先核对我的订单，避免重复下单"),
    QUOTE_ALREADY_USED("71000188", ErrorCode.QUOTE_CHANGED, "该报价已下单，请查看原订单"),
    CHECKOUT_APPROVAL_REQUIRED("71000189", ErrorCode.ORDER_APPROVAL_TOKEN_INVALID, "请先完成本次订单的负责人验证"),
    CHECKOUT_SIGNATURE_REQUIRED("71000190", ErrorCode.STATE_CONFLICT, "请先阅读本次预结算合同并由实际下单人手写签署"),
    SIGNATURE_CHANGED("71000191", ErrorCode.STATE_CONFLICT, "签署信息已变化，请重新预结算"),
    CREDIT_RELEASE_FAILED("71000192", ErrorCode.STATE_CONFLICT, "本次账期订单未能放行，请核对签署状态"),
    CASH_PAYMENT_DISABLED("71000193", ErrorCode.STATE_CONFLICT, "现金即时支付已停用，请查看可用支付方式或联系客服"),
    CLUB_APPROVER_MISSING("71000195", ErrorCode.STATE_CONFLICT, "俱乐部未配置有效的验证负责人，请联系管理员"),
    ADDRESS_NOT_FOUND("71000196", ErrorCode.NOT_FOUND, "收货地址不存在或不可用，请重新选择收货地址"),
    TERM_UNAVAILABLE("71000197", ErrorCode.STATE_CONFLICT, "所选账期档位不可用，请重新选择支付方式"),
    CREDIT_INSUFFICIENT("71000198", ErrorCode.STATE_CONFLICT, "俱乐部可用账期额度不足，请调整购买数量或更换支付方式"),
    TERM_CONTRACT_INACTIVE("71000199", ErrorCode.STATE_CONFLICT, "所选账期档位的合同尚未生效，请更换档位或联系管理员"),
    PERSONAL_CREDIT_FORBIDDEN("71000200", ErrorCode.FORBIDDEN, "个人采购仅支持微信支付，请切换支付方式"),

    // 采购主体、短信、报价与归档
    CLUB_SELECTION_REQUIRED("71000201", ErrorCode.INVALID_PARAMETER, "当前有多个可采购俱乐部，请先选择俱乐部"),
    CLUB_INVISIBLE("71000202", ErrorCode.NOT_FOUND, "所选俱乐部不存在或无采购权限，请重新选择俱乐部"),
    BUYER_PHONE_REQUIRED("71000203", ErrorCode.FORBIDDEN, "请先完成下单手机号核验"),
    APPROVAL_SMS_UNAVAILABLE("71000204", ErrorCode.ORDER_SMS_UNAVAILABLE, "负责人短信验证暂未开通，请联系管理员"),
    APPROVAL_SMS_FREQUENT("71000205", ErrorCode.RATE_LIMITED, "验证码发送过于频繁，请稍后重试"),
    APPROVAL_ATTEMPTS_EXCEEDED("71000208", ErrorCode.RATE_LIMITED, "验证码尝试次数已达上限，请在倒计时结束后重新发送"),
    APPROVAL_SMS_DAILY_LIMIT("71000260", ErrorCode.ORDER_SMS_UPSTREAM_FAILURE, "负责人手机号已达到今日短信发送上限，本次未发送验证码，请勿重复操作"),
    APPROVAL_SMS_PENDING("71000209", ErrorCode.RATE_LIMITED, "验证码发送尚未确认，请稍后重试"),
    PERSONAL_APPROVAL_FORBIDDEN("71000210", ErrorCode.FORBIDDEN, "个人采购无需负责人验证"),
    APPROVER_PHONE_INVALID("71000211", ErrorCode.STATE_CONFLICT, "俱乐部负责人手机号缺失或格式无效，请联系管理员"),
    CHECKOUT_SKU_DUPLICATE("71000212", ErrorCode.INVALID_PARAMETER, "同一售卖规格请合并数量后提交"),
    CHECKOUT_TERM_REQUIRED("71000213", ErrorCode.INVALID_PARAMETER, "账期支付请选择账期档位"),
    QUOTE_SCOPE_MISMATCH("71000214", ErrorCode.QUOTE_SCOPE_MISMATCH, "下单信息与预结算不一致，请重新确认"),
    QUOTE_CHANGED("71000215", ErrorCode.QUOTE_CHANGED, "报价已失效或成交条件发生变化，请重新预结算"),
    CONTRACT_ARCHIVE_UNAVAILABLE("71000216", ErrorCode.OBJECT_STORAGE_UNAVAILABLE, "合同归档暂不可用，请稍后再试或更换支付方式"),
    SEAL_TOO_LARGE("71000217", ErrorCode.STATE_CONFLICT, "合同电子章超过 8 MiB，请联系管理员"),
    SIGNED_PDF_FAILED("71000219", ErrorCode.STATE_CONFLICT, "签署文件生成失败，请联系管理员核对合同模板与字体"),

    // 接口字段与请求参数
    CASH_RULE_VERSION_REQUIRED("71000220", ErrorCode.INVALID_PARAMETER, "缺少规则版本号，请刷新后重新编辑"),
    CASH_RULE_ID_INVALID("71000221", ErrorCode.INVALID_PARAMETER, "折扣规则编号必须大于零"),
    CASH_RULE_FIELD_FORBIDDEN("71000222", ErrorCode.INVALID_PARAMETER, "现金折扣定期配置仅授权销售设置折扣范围，请刷新后再提交"),
    SIGNATURE_ITEM_FIELD_INVALID("71000224", ErrorCode.INVALID_PARAMETER, "签收明细只允许提交行类型、来源行编号和实签件数"),
    SIGNATURE_FIELD_INVALID("71000225", ErrorCode.INVALID_PARAMETER, "只需提交本批实签明细"),
    SUBMISSION_KEY_INVALID("71000226", ErrorCode.INVALID_PARAMETER, "下单请求号无效，请核对原请求号"),
    RETURN_ITEM_FIELD_INVALID("71000227", ErrorCode.INVALID_PARAMETER, "售后明细只允许提交签收明细编号和申请数量"),
    RETURN_LINES_ONLY("71000230", ErrorCode.INVALID_PARAMETER, "只需提交签收明细和数量"),
    RETURN_READ_ONLY_FIELDS("71000231", ErrorCode.INVALID_PARAMETER, "无需提交退款金额、编号或审核结果"),
    RETURN_PHOTO_DUPLICATE("71000232", ErrorCode.INVALID_PARAMETER, "请勿重复选择同一张售后照片"),
    CLUB_ID_INVALID("71000240", ErrorCode.INVALID_PARAMETER, "俱乐部编号无效，请重新选择俱乐部"),
    CART_ITEM_ID_INVALID("71000241", ErrorCode.INVALID_PARAMETER, "购物车明细编号无效，请刷新后重试"),
    CART_ITEM_VERSION_INVALID("71000242", ErrorCode.INVALID_PARAMETER, "购物车明细版本号无效，请刷新后重试"),
    ADDRESS_ID_INVALID("71000243", ErrorCode.INVALID_PARAMETER, "收货地址编号无效，请重新选择地址"),
    SEAL_FILE_TOO_LARGE("71000244", ErrorCode.PAYLOAD_TOO_LARGE, "电子章大小超限"),
    SEAL_FILE_INVALID("71000245", ErrorCode.INVALID_PARAMETER, "电子章文件无效"),
    SALES_RATE_REQUIRED("71000246", ErrorCode.INVALID_PARAMETER, "请选择销售折扣"),
    CREDIT_ROLE_FORBIDDEN("71000247", ErrorCode.FORBIDDEN, "仅已开通账期权限的店长或负责人可使用账期支付，请改用微信支付或联系管理员"),
    CASH_TERM_FORBIDDEN("71000248", ErrorCode.INVALID_PARAMETER, "现金支付请勿填写账期档位"),
    CASH_RULE_VERSION_INVALID("71000249", ErrorCode.INVALID_PARAMETER, "折扣规则版本号必须大于零"),

    // 商品、赠品与单位换算
    GIFT_OPTION_INVALID("71000250", ErrorCode.STATE_CONFLICT, "所选赠品已失效或未满足赠送条件，请重新选择赠品"),
    GIFT_BASE_UNIT_MISSING("71000251", ErrorCode.STATE_CONFLICT, "赠品基础单位缺失，请联系客服核对"),
    OFFER_UNAVAILABLE("71000252", ErrorCode.STATE_CONFLICT, "商品已停售或暂不可售，请重新选择商品"),
    OFFER_SKU_MISMATCH("71000253", ErrorCode.STATE_CONFLICT, "所选规格与在售商品不符，请重新选择规格"),
    SKU_UNIT_MISSING("71000254", ErrorCode.STATE_CONFLICT, "商品基础单位缺失，请联系客服核对"),
    PACK_OR_PRICE_INVALID("71000255", ErrorCode.STATE_CONFLICT, "商品的包装数量或售价异常，请联系客服"),
    BELOW_MINIMUM("71000256", ErrorCode.STATE_CONFLICT, "购买数量未达到起订量，请增加购买数量"),
    UNIT_QUANTITY_OVERFLOW("71000257", ErrorCode.STATE_CONFLICT, "商品换算后的件数过多，请减少购买数量"),
    APPROVAL_TIME_PENDING("71000258", ErrorCode.STATE_CONFLICT, "负责人验证结果暂不可用，请稍后重试，无需重新获取验证码"),
    CREDIT_CANCELLATION_BLOCKED("71000259", ErrorCode.STATE_CONFLICT, "账期订单不支持直接取消，请联系平台处理");

    private final String number;
    private final ErrorCode code;
    private final String detail;

    TradeError(String number, ErrorCode code, String detail) {
        this.number = number;
        this.code = code;
        this.detail = detail;
    }

    @Override
    public String number() {
        return number;
    }

    @Override
    public ErrorCode code() {
        return code;
    }

    @Override
    public String detail() {
        return detail;
    }
}
