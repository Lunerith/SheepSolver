package com.sheepsolver.board.domain.utils;

import lombok.experimental.UtilityClass;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 地图标识处理工具
 *
 * @author Lunerith
 * @since 1.0.0
 */

@UtilityClass
public class MapIdUtils {

    private final Pattern MAP_ID_PATTERN = Pattern.compile("[a-f0-9]{32}", Pattern.CASE_INSENSITIVE);

    /**
     * 规范化并校验地图标识
     *
     * @param mapMd5 地图标识
     * @return 小写地图标识
     */
    public String normalize(String mapMd5) {
        if (mapMd5 == null) throw new IllegalArgumentException("地图标识必须是 32 位十六进制字符串");
        String normalized = mapMd5.strip().toLowerCase(Locale.ROOT);
        if (!MAP_ID_PATTERN.matcher(normalized).matches()) throw new IllegalArgumentException("地图标识必须是 32 位十六进制字符串");
        return normalized;
    }

    /**
     * 规范化可选地图标识
     *
     * @param mapMd5 地图标识
     * @return 小写地图标识, 未提供时返回空字符串
     */
    public String normalizeOptional(String mapMd5) {
        return mapMd5 == null || mapMd5.isBlank() ? "" : normalize(mapMd5);
    }
}
