package com.sheepsolver.board;

import java.util.List;

/** 从 match_data 还原的一关牌局。 */
public record GameLevel(
        int levelIndex,
        int levelKey,
        String mapMd5,
        List<GameCard> cards,
        LightningConfig lightningConfig) {

    public GameLevel(int levelIndex, int levelKey, String mapMd5, List<GameCard> cards) {
        this(levelIndex, levelKey, mapMd5, cards, null);
    }

    public GameLevel {
        cards = List.copyOf(cards);
    }
}
