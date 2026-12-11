package com.sheepsolver.proxy.infrastructure.constants;

import java.util.regex.Pattern;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * 游戏流量识别相关常量
 *
 * @author Lunerith
 * @since 1.0.0
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class GameTrafficConstants {

    // 游戏主域名
    public static final String GAME_DOMAIN = "easygame2021.com";

    // 大世界静态地图主机名
    public static final String STATIC_MAP_HOST = "cat-match-static.easygame2021.com";

    // 普通关卡牌局信息接口路径
    public static final String DAILY_MAP_INFO_PATH = "/sheep/v1/game/map_info_ex";

    // 大世界牌局启动接口路径
    public static final String WORLD_GAME_START_PATH = "/sheep/v1/game/world/game_start";

    // TODO: 确认 need_seed=true 时后续种子请求的接口路径和响应格式, 再接入种子补全流程

    // 静态地图文件路径模式
    public static final Pattern STATIC_MAP_PATH_PATTERN = Pattern.compile("/maps/[a-f0-9]{32}\\.map", Pattern.CASE_INSENSITIVE);
}
