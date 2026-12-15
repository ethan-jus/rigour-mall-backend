package com.rigour.mall.identity.api;

/**
 * 后台订单关键字匹配到的用户标识，避免检索时加载完整档案。
 *
 * @param id 仅供未保存业务编号的历史订单匹配的用户内部 ID。
 * @param userNo 用户业务编号。
 */
public record OrderBuyerKey(long id, String userNo) {}
