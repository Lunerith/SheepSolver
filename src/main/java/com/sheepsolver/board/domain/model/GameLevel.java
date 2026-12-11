package com.sheepsolver.board.domain.model;

import com.sheepsolver.board.domain.enums.RestoreMethod;
import com.sheepsolver.board.domain.utils.MapIdUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 表示牌局中的一个完整关卡
 *
 * @param levelIndex      关卡在当前牌局中的顺序
 * @param levelKey        游戏服务返回的关卡标识
 * @param mapMd5          关卡对应的地图标识
 * @param restoreMethod   牌面还原方式
 * @param cards           当前关卡中的全部牌
 * @param lightningConfig 闪电牌配置
 *
 * @author Lunerith
 * @since 1.0.0
 */
public record GameLevel(int levelIndex, int levelKey, String mapMd5, RestoreMethod restoreMethod, List<GameCard> cards, LightningConfig lightningConfig) {

    /** 校验并创建完整关卡对象 */
    public GameLevel {
        if (levelIndex <= 0) throw new IllegalArgumentException("关卡顺序必须大于 0");
        if (restoreMethod == null) throw new IllegalArgumentException("牌面还原方式不能为空");
        if (cards == null || cards.isEmpty()) throw new IllegalArgumentException("关卡不能没有牌");

        mapMd5 = MapIdUtils.normalizeOptional(mapMd5);
        if (restoreMethod == RestoreMethod.STATIC_MAP_AND_SEED && mapMd5.isBlank()) throw new IllegalArgumentException("静态地图还原方式必须提供地图标识");

        Set<Integer> indexes = new HashSet<>();
        Set<String> ids = new HashSet<>();

        for (GameCard card : cards) {
            if (card == null) throw new IllegalArgumentException("关卡不能包含空牌");
            if (!indexes.add(card.index())) throw new IllegalArgumentException("关卡中存在重复的牌索引：" + card.index());
            if (!ids.add(card.id())) throw new IllegalArgumentException("关卡中存在重复的牌 ID：" + card.id());
        }

        cards = List.copyOf(cards);
    }
}
