package com.sheepsolver.board.domain.model;

/**
 * 表示牌局中的一张牌及其牌面属性
 *
 * @param index    牌在当前关卡中的索引
 * @param id       牌的唯一标识
 * @param layer    牌所在的图层编号
 * @param x        牌在牌面中的横坐标
 * @param y        牌在牌面中的纵坐标
 * @param type     牌型编号
 * @param moldType 牌的基础模具类型
 * @param metaType 牌的特殊类型
 * @param metaData 牌的特殊附加数据
 *
 * @author Lunerith
 * @since 1.0.0
 */
public record GameCard(
        int index,
        String id,
        int layer,
        int x,
        int y,
        int type,
        int moldType,
        int metaType,
        int metaData) {

    /** 校验牌面基础数据 */
    public GameCard {
        if (index < 0) throw new IllegalArgumentException("牌索引不能小于 0");
        if (id == null || id.isBlank()) throw new IllegalArgumentException("牌 ID 不能为空");
        if (layer < 0) throw new IllegalArgumentException("牌层级不能小于 0");
    }
}