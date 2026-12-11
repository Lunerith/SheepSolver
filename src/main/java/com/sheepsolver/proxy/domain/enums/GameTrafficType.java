package com.sheepsolver.proxy.domain.enums;

/**
 * 游戏流量类型
 *
 * @author Lunerith
 * @since 1.0.0
 */
public enum GameTrafficType {

    DAILY_MAP_INFO,     // 普通关卡牌局信息
    WORLD_GAME_START,   // 大世界牌局启动信息
    STATIC_MAP,         // 静态地图文件
    OTHER               // 非目标游戏流量
}
