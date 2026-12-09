package com.sheepsolver.board;

/** 一张牌的逻辑类型与牌面坐标。 */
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
}
