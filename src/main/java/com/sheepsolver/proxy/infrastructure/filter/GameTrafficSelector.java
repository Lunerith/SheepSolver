package com.sheepsolver.proxy.infrastructure.filter;

import com.sheepsolver.proxy.domain.enums.GameTrafficType;
import com.sheepsolver.proxy.infrastructure.utils.GameTrafficUtils;
import lombok.experimental.UtilityClass;

import static com.sheepsolver.proxy.infrastructure.constants.GameTrafficConstants.DAILY_MAP_INFO_PATH;
import static com.sheepsolver.proxy.infrastructure.constants.GameTrafficConstants.GAME_DOMAIN;
import static com.sheepsolver.proxy.infrastructure.constants.GameTrafficConstants.STATIC_MAP_HOST;
import static com.sheepsolver.proxy.infrastructure.constants.GameTrafficConstants.WORLD_GAME_START_PATH;
import static com.sheepsolver.proxy.infrastructure.constants.GameTrafficConstants.STATIC_MAP_PATH_PATTERN;

/**
 * 游戏请求流量识别器
 *
 * @author Lunerith
 * @since 1.0.0
 */

@UtilityClass
public class GameTrafficSelector {

    /**
     * 判断请求所属的游戏流量类型
     *
     * @param method HTTP 请求方法
     * @param host   HTTP 请求主机
     * @param uri    HTTP 请求 URI
     * @return 游戏流量类型
     */
    public GameTrafficType select(String method, String host, String uri) {
        if (method == null || method.isBlank()) return GameTrafficType.OTHER;
        String normalizedHost = GameTrafficUtils.normalizeHost(host);

        if (!GAME_DOMAIN.equals(normalizedHost) && !normalizedHost.endsWith("." + GAME_DOMAIN)) return GameTrafficType.OTHER;
        String path = GameTrafficUtils.extractPath(uri);

        if (DAILY_MAP_INFO_PATH.equals(path)) return GameTrafficType.DAILY_MAP_INFO;
        if (WORLD_GAME_START_PATH.equals(path)) return GameTrafficType.WORLD_GAME_START;
        if (STATIC_MAP_HOST.equals(normalizedHost) && STATIC_MAP_PATH_PATTERN.matcher(path).matches()) return GameTrafficType.STATIC_MAP;

        return GameTrafficType.OTHER;
    }
}
