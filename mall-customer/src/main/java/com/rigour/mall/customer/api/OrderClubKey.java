package com.rigour.mall.customer.api;

/**
 * 后台订单关键字匹配到的俱乐部标识，避免检索时加载完整档案。
 *
 * @param id 仅供未保存业务编号的历史订单匹配的俱乐部内部 ID。
 * @param clubCode 俱乐部业务编号。
 */
public record OrderClubKey(long id, String clubCode) {}
