package com.sheepsolver.board.domain.enums;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

/**
 * 表示牌面的还原方式
 *
 * @author Lunerith
 * @since 1.0.0
 */

@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public enum RestoreMethod {

    RUNTIME_MATCH_DATA("运行时牌局数据"),      // 从接口返回的运行时牌局数据中直接还原
    STATIC_MAP_AND_SEED("静态地图和地图种子");  // 根据静态地图文件和地图种子还原

    private final String label;
}