package com.rigour.mall.operations.internal;

import com.rigour.mall.operations.api.Banners.Banner;
import com.rigour.mall.operations.api.Banners.Counts;
import com.rigour.mall.operations.api.Banners.Draft;
import com.rigour.mall.operations.api.Banners.Image;
import com.rigour.mall.operations.api.Banners.Setting;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;

@Mapper
interface BannerMapper {
    record Position(long id, int sortOrder, long version) {}

    Banner get(long id);
    List<Banner> list(long offset, int limit);
    Counts counts();
    List<Banner> candidates(LocalDateTime now);
    Setting setting(boolean lock);
    int interval(long staffId, long version, int seconds);
    boolean created(long staffId, String key);
    Integer lastOrder();
    List<Position> positions();
    int insert(long staffId, long id, String key, Draft draft, Image image, int sortOrder);
    int edit(long staffId, long id, long version, Draft draft, Image image);
    int visibility(long staffId, Banner banner, boolean enabled);
    int move(long staffId, Position row, int sortOrder);
    int delete(long staffId, long id, long version);
    Long lockReference(long bannerId);
    boolean referenced(long fileId, String key);
}
