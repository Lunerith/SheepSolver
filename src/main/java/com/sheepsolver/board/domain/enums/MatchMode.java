package com.sheepsolver.board.domain.enums;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

/**
 * 表示牌局所属的游戏模式
 *
 * @author Lunerith
 * @since 1.0.0
 */
@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public enum MatchMode {

    DAILY("普通关卡"),    // 普通关卡模式
    WORLD("羊羊大世界"),  // 羊羊大世界模式
    UNKNOWN("未知模式");  // 尚未识别的牌局模式

    private final String label;
}