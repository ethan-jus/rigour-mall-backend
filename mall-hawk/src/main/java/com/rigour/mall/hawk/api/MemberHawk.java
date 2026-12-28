package com.rigour.mall.hawk.api;

import java.util.List;

/**
 * 小程序会员按已核验手机号查看台球系统中自己有效管理的俱乐部与当前设备。
 * 商城不保存手机号与台球俱乐部的映射，每次查询由台球服务按手机号判定有效管理员关系。
 */
public interface MemberHawk {
    /** 会员有效管理的俱乐部及当前设备统计分页。 */
    record ClubPage(List<HawkDashboard.Club> items, long total, int page, int size) {
        public ClubPage {
            items = items == null ? List.of() : List.copyOf(items);
        }
    }

    /** 会员有效管理俱乐部的当前设备分页，不含个人活动记录。 */
    record DevicePage(List<HawkDashboard.Device> items, long total, int page, int size) {
        public DevicePage {
            items = items == null ? List.of() : List.copyOf(items);
        }
    }

    /**
     * 查询会员有效管理的俱乐部。
     *
     * @param memberId 当前已认证会员主键，仅用于台球侧审计，不参与权限判定
     * @param verifiedPhone 会员已核验手机号，由服务端从会员档案读取
     * @param page 从 1 开始的页码
     * @param size 每页 1 至 100 条
     */
    ClubPage clubs(long memberId, String verifiedPhone, int page, int size);

    /**
     * 查询会员有效管理俱乐部的当前设备；俱乐部不存在或不在会员管理范围时按未找到处理。
     *
     * @param clubId 台球俱乐部 ID，十进制字符串
     * @param keyword 设备名称或 SN 筛选词，可为空
     */
    default DevicePage devices(long memberId, String verifiedPhone, String clubId, String keyword, int page, int size) {
        return devices(memberId, verifiedPhone, clubId, keyword, null, null, page, size);
    }

    DevicePage devices(long memberId, String verifiedPhone, String clubId, String keyword,
                       String tab, String deviceId, int page, int size);
}
